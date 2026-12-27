package com.reelcap.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.whisper.ModelManager
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModelCardState(val model: WhisperModel = WhisperModel.BASE, val state: ModelState = ModelState.NotDownloaded)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val models: ModelManager,
    val renderer: CaptionRenderer,
) : ViewModel() {

    val modelCard: StateFlow<ModelCardState> = combine(settings.settings, models.states) { s, states ->
        ModelCardState(s.model, states[s.model] ?: ModelState.NotDownloaded)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ModelCardState())

    fun selectModel(m: WhisperModel) = viewModelScope.launch { settings.setModel(m) }
    fun download() = models.download(modelCard.value.model)

    /** Saves what the user told us in onboarding as their defaults. */
    fun applyAnswers(language: Language, script: ScriptMode, editStyle: com.reelcap.app.data.EditStyle, templateId: String) = viewModelScope.launch {
        // Saved to the end, also when onboarding closes right after.
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            settings.setLanguage(language)
            settings.setScript(script)
            settings.setEditStyle(editStyle)
            settings.setDefaultTemplate(templateId)
        }
    }
}
