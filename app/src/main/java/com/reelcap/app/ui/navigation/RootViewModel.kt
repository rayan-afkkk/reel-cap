package com.reelcap.app.ui.navigation

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.Templates
import com.reelcap.app.work.ProcessingWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class Gate { Loading, Onboarding, Paywall, Main }

sealed interface LaunchRequest {
    data class OpenProject(val id: String) : LaunchRequest
    data class ImportVideo(val uri: Uri) : LaunchRequest
    /** Debug only: open the most recent project in "editor", "export" or "new". */
    data class OpenLatest(val target: String) : LaunchRequest
}

/** Debug-only tab switch requests (CI screenshots). */
object DebugNav {
    /** Opens the + menu (screenshot runs). */
    val createMenu = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Legal page to open: "terms", "privacy" or "licenses" (screenshot runs). */
    val legal = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val tab = kotlinx.coroutines.flow.MutableStateFlow<com.reelcap.app.ui.components.Tab?>(null)
    /** Media to add as B-roll in the open editor. */
    val broll = kotlinx.coroutines.flow.MutableStateFlow<Uri?>(null)
    /**
     * "add URI", "back URI", "attach URI" (next to the chat message) or "give URI" (what the chat asked for);
     * "studio", "blur", "original" or a colour for the background (screenshot runs).
     */
    val picture = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Video to add as the next clip in the open editor (screenshot runs). */
    val addClip = kotlinx.coroutines.flow.MutableStateFlow<Uri?>(null)
    /** Media to auto-place as B-roll in the open editor. */
    val autoBroll = kotlinx.coroutines.flow.MutableStateFlow<List<Uri>?>(null)
    /** Index of a motion graphic to jump to in the editor (screenshot runs). */
    val graphic = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    val clearSelection = kotlinx.coroutines.flow.MutableStateFlow(false)
    val closeIdeas = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Text overlay to add at the playhead, and a color filter to apply (screenshot runs). */
    val text = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val grade = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** "TYPE:design" graphic to add at the playhead (screenshot runs). */
    val addGraphic = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val clearBroll = kotlinx.coroutines.flow.MutableStateFlow(false)
    val follow = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** "all:x,y,scale", "one:x,y,scale" or "reset": caption placement (screenshot runs). */
    val seek = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    val place = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Taps "Remove music" on a blocked import (screenshot runs). */
    val removeMusic = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Onboarding step to jump to, with sample answers filled in (screenshot runs). */
    val onboardingStep = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    /** Forces dark (true) or light (false) over the Appearance setting (screenshot runs). */
    val dark = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)
    /** Opens the plans: "open", or "limit" for the free-videos-used-up message (screenshot runs). */
    val paywall = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A request to send to the editor chat, and whether to open its model menu (screenshot runs). */
    val chat = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val chatModels = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Editor tool to open, by name; any other word closes the open one (screenshot runs). */
    val panel = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

@HiltViewModel
class RootViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val entitlements: EntitlementRepository,
    private val projects: ProjectRepository,
    private val freeQuota: com.reelcap.app.data.FreeQuota,
) : ViewModel() {

    /** The plans show once, right after onboarding; closing them goes on with the free plan. */
    private val introPaywall = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** The plans are up over the app, so other pop-ups wait. */
    val plansOpen = kotlinx.coroutines.flow.MutableStateFlow(false)

    val gate: StateFlow<Gate> = combine(settings.settings, entitlements.isPro, entitlements.resolved, introPaywall) { s, pro, resolved, intro ->
        when {
            !s.loaded || !resolved -> Gate.Loading
            !s.onboardingDone -> Gate.Onboarding
            intro && !pro && com.reelcap.app.update.Live.current.onboarding.showPlans -> Gate.Paywall
            else -> Gate.Main
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Gate.Loading)

    val isPro: StateFlow<Boolean> = entitlements.isPro

    /** Free videos left this week, or null with Pro (no limit). */
    val freeLeft: StateFlow<Int?> = combine(freeQuota.uses, entitlements.isPro, com.reelcap.app.update.Live.config) { uses, pro, _ ->
        if (pro) null else freeQuota.left(uses)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun closeIntroPaywall() { introPaywall.value = false }

    /** Null when a new video can start; otherwise why not (shown on the plans). */
    fun blockedReason(): String? {
        if (entitlements.isPro.value || freeQuota.left() > 0) return null
        val n = freeQuota.perWeek
        val next = freeQuota.nextAt()?.let { at ->
            val t = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
            " Your next free one is ready " + java.time.format.DateTimeFormatter.ofPattern("EEEE, h:mm a").format(t) + "."
        }.orEmpty()
        com.reelcap.app.analytics.Analytics.event("free_limit")
        return if (n == 0) "New videos need Edio Pro." else "You've made your $n free videos this week.$next"
    }

    val haptics: StateFlow<Boolean> = settings.settings.map { it.haptics }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun finishOnboarding() {
        introPaywall.value = !entitlements.isPro.value
        viewModelScope.launch { settings.setOnboardingDone(true) }
    }

    /** Creates a project from a picked video and starts processing. */
    /**
     * [removeMusic]: the person chose "Remove music" on the + menu, so the music comes out first
     * (keeping the voice), then the video is captioned and opens in the editor as usual.
     */
    fun createProject(uri: Uri, templateId: String?, removeMusic: Boolean = false, onCreated: (String) -> Unit) = viewModelScope.launch {
        try {
            val s = settings.current()
            var project = projects.createFromUri(uri, s)
            Templates.byId(templateId)?.let { t -> project = projects.save(project.copy(style = t.style)) }
            if (!entitlements.isPro.value) { freeQuota.take(); com.reelcap.app.analytics.Analytics.event("free_video") }
            if (removeMusic) {
                project = projects.save(project.copy(removeMusic = true))
                com.reelcap.app.analytics.Analytics.event("music_remove_menu")
            }
            ProcessingWorker.enqueue(context, project.id)
            com.reelcap.app.analytics.Analytics.event("project_created")
            onCreated(project.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.reelcap.app.analytics.Analytics.error(e, "create project")
            android.widget.Toast.makeText(
                context,
                com.reelcap.app.data.UserErrors.message(e, "Edio couldn't open that video. Try another one."),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    suspend fun latestProjectId(): String? =
        projects.projects.first { it != null }?.maxByOrNull { it.updatedAt }?.id

    /** Where to open [id]: true for the editor, false while it's still being made, null if it's gone. */
    suspend fun isReady(id: String): Boolean? = projects.load(id)?.let { it.stage == com.reelcap.app.data.Stage.READY }
}
