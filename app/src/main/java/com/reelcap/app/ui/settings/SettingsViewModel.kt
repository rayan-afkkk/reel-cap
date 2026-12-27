package com.reelcap.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.Language
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Settings
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.whisper.ModelManager
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val models: ModelManager,
    private val entitlements: EntitlementRepository,
    private val aiQuota: com.reelcap.app.smart.AiQuota,
    val renderer: com.reelcap.app.caption.CaptionRenderer,
) : ViewModel() {
    val settings: StateFlow<Settings> = repo.settings
    val modelStates: StateFlow<Map<WhisperModel, ModelState>> = models.states
    val isPro: StateFlow<Boolean> = entitlements.isPro
    val hasAi: StateFlow<Boolean> = entitlements.hasAi
    val freeAccess: StateFlow<Boolean> = entitlements.freeAccess
    val reviewAccess: StateFlow<Boolean> = entitlements.reviewAccess

    val usage: StateFlow<com.reelcap.app.smart.AiUsage> = aiQuota.usage
    fun scenesLeft(used: com.reelcap.app.smart.AiUsage): Int = aiQuota.scenesLeft(used)

    data class Notice(val title: String, val text: String)

    private val _message = MutableStateFlow<Notice?>(null)
    val message: StateFlow<Notice?> = _message.asStateFlow()

    fun setLanguage(v: Language) = viewModelScope.launch { repo.setLanguage(v) }
    fun setScript(v: ScriptMode) = viewModelScope.launch { repo.setScript(v) }
    fun setModel(v: WhisperModel) = viewModelScope.launch { repo.setModel(v) }
    fun setEditStyle(v: com.reelcap.app.data.EditStyle) = viewModelScope.launch {
        repo.setEditStyle(v)
        com.reelcap.app.analytics.Analytics.event("edit_style_default", v.name.lowercase())
    }
    fun setTemplate(id: String) = viewModelScope.launch { repo.setDefaultTemplate(id) }
    fun setCutSilences(v: Boolean) = viewModelScope.launch { repo.setCutSilences(v) }
    fun setThreshold(v: Float) = viewModelScope.launch { repo.setSilenceThreshold(v) }
    fun setAutoZoom(v: Boolean) = viewModelScope.launch { repo.setAutoZoom(v) }
    fun setHaptics(v: Boolean) = viewModelScope.launch { repo.setHaptics(v) }
    fun setSimpleEditor(v: Boolean) = viewModelScope.launch { repo.setSimpleEditor(v) }
    fun setAppearance(v: com.reelcap.app.data.Appearance) = viewModelScope.launch { repo.setAppearance(v) }
    fun setResolution(v: Resolution) = viewModelScope.launch { repo.setDefaultResolution(v) }
    fun setFps(v: Int) = viewModelScope.launch { repo.setDefaultFps(v) }
    fun download(m: WhisperModel) = models.download(m)
    fun cancelDownload(m: WhisperModel) = models.cancel(m)
    fun deleteModel(m: WhisperModel) = models.delete(m)

    fun restore() = viewModelScope.launch {
        val text = when (entitlements.refreshPurchases()) {
            true -> "Purchases restored. Edio Pro is active."
            false -> "No purchases found for this Google account."
            null -> "Couldn't reach Google Play. Check your connection and try again."
        }
        _message.value = Notice("Restore purchases", text)
    }

    fun enterCode(code: String) = viewModelScope.launch {
        _message.value = if (entitlements.enterReviewCode(code)) Notice("Everything is unlocked", "Pro and the AI chat are open on this phone.")
        else Notice("That code didn't work", "Check the code and your internet connection, then try again.")
    }

    fun clearMessage() { _message.value = null }
}
