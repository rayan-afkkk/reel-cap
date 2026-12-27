package com.reelcap.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.reelcap.app.di.AppScope
import com.reelcap.app.whisper.WhisperModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

// A damaged settings file (power cut mid-write) is replaced with defaults instead of crashing
// the app on every launch.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

enum class Appearance(val label: String) { SYSTEM("Auto"), LIGHT("Light"), DARK("Dark") }

data class Settings(
    val loaded: Boolean = false,
    val onboardingDone: Boolean = false,
    val language: Language = Language.AUTO,
    val script: ScriptMode = ScriptMode.ROMAN,
    val model: WhisperModel = WhisperModel.BASE,
    /** How new videos are edited, one of [EditStyle.starts]. */
    val editStyle: EditStyle = EditStyle.CREATOR,
    val defaultTemplateId: String = Templates.CREATOR,
    val cutSilences: Boolean = true,
    val silenceThresholdDb: Float = -40f,
    val autoZoom: Boolean = true,
    val haptics: Boolean = true,
    val defaultResolution: Resolution = Resolution.P1080,
    val defaultFps: Int = 30,
    val cachedPro: Boolean = false,
    val appearance: Appearance = Appearance.LIGHT,
    /** Shows only the main editing tools; the rest stay one tap away. On for new users. */
    val simpleEditor: Boolean = true,
)

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope scope: CoroutineScope,
) {
    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val language = stringPreferencesKey("language")
        val script = stringPreferencesKey("script")
        val model = stringPreferencesKey("model")
        val editStyle = stringPreferencesKey("edit_style")
        val template = stringPreferencesKey("default_template")
        val looks = intPreferencesKey("looks")
        val cutSilences = booleanPreferencesKey("cut_silences")
        val threshold = floatPreferencesKey("silence_threshold_db")
        val autoZoom = booleanPreferencesKey("auto_zoom")
        val haptics = booleanPreferencesKey("haptics")
        val resolution = stringPreferencesKey("default_resolution")
        val fps = intPreferencesKey("default_fps")
        val cachedPro = booleanPreferencesKey("cached_pro")
        val appearance = stringPreferencesKey("appearance")
        val simpleEditor = booleanPreferencesKey("simple_editor")
    }

    private companion object { const val LOOKS = 2 }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { v -> runCatching { enumValueOf<E>(v) }.getOrNull() } ?: default

    val settings: StateFlow<Settings> = context.dataStore.data.catch { e ->
        // Unreadable storage: run on defaults rather than crash.
        if (e is java.io.IOException) emit(emptyPreferences()) else throw e
    }.map { p ->
        Settings(
            loaded = true,
            onboardingDone = p[K.onboarding] ?: false,
            language = p.enum(K.language, Language.AUTO),
            script = p.enum(K.script, ScriptMode.ROMAN),
            model = p.enum(K.model, WhisperModel.BASE),
            editStyle = if (p.enum(K.editStyle, EditStyle.CREATOR) == EditStyle.POPUPS) EditStyle.POPUPS else EditStyle.CREATOR,
            // Styles picked before titles existed were too big to go with them: those start on the new look once.
            defaultTemplateId = p[K.template]?.takeIf { (p[K.looks] ?: 1) >= LOOKS } ?: Templates.CREATOR,
            cutSilences = p[K.cutSilences] ?: true,
            silenceThresholdDb = p[K.threshold] ?: -40f,
            autoZoom = p[K.autoZoom] ?: true,
            haptics = p[K.haptics] ?: true,
            defaultResolution = p.enum(K.resolution, Resolution.P1080),
            defaultFps = p[K.fps] ?: 30,
            cachedPro = p[K.cachedPro] ?: false,
            appearance = p.enum(K.appearance, Appearance.LIGHT),
            simpleEditor = p[K.simpleEditor] ?: true,
        )
    }.stateIn(scope, SharingStarted.Eagerly, Settings())

    suspend fun current(): Settings = settings.first { it.loaded }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) = change(key.name) { it[key] = value }

    private suspend fun change(name: String, block: (MutablePreferences) -> Unit) {
        // A full disk must not crash whoever changed a setting; the old value just stays.
        try {
            context.dataStore.edit { block(it) }
        } catch (e: java.io.IOException) {
            android.util.Log.w("Settings", "Could not save $name", e)
        }
    }

    suspend fun setOnboardingDone(done: Boolean) = set(K.onboarding, done)
    suspend fun setLanguage(v: Language) = set(K.language, v.name)
    suspend fun setScript(v: ScriptMode) = set(K.script, v.name)
    suspend fun setModel(v: WhisperModel) = set(K.model, v.name)
    suspend fun setDefaultTemplate(id: String) = change("template") { it[K.template] = id; it[K.looks] = LOOKS }

    /** How new videos are edited, with the captions that go with it (which can still be changed on their own after). */
    suspend fun setEditStyle(v: EditStyle) = change("edit style") {
        // Going back to pop-ups brings back the captions someone had picked before titles existed.
        val before = it[K.template]?.takeIf { _ -> v == EditStyle.POPUPS && (it[K.looks] ?: 1) < LOOKS }
        it[K.editStyle] = v.name
        it[K.template] = before ?: v.captions
        it[K.looks] = LOOKS
    }
    suspend fun setCutSilences(v: Boolean) = set(K.cutSilences, v)
    suspend fun setSilenceThreshold(v: Float) = set(K.threshold, v)
    suspend fun setAutoZoom(v: Boolean) = set(K.autoZoom, v)
    suspend fun setHaptics(v: Boolean) = set(K.haptics, v)
    suspend fun setDefaultResolution(v: Resolution) = set(K.resolution, v.name)
    suspend fun setDefaultFps(v: Int) = set(K.fps, v)
    suspend fun setCachedPro(v: Boolean) = set(K.cachedPro, v)
    suspend fun setAppearance(v: Appearance) = set(K.appearance, v.name)
    suspend fun setSimpleEditor(v: Boolean) = set(K.simpleEditor, v)
}
