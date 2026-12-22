package com.reelcap.app.ui.export

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.Status
import com.reelcap.app.render.ExportFailure
import com.reelcap.app.render.ExportPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ExportPhase {
    data object Setup : ExportPhase
    data class Rendering(val progress: Float) : ExportPhase
    data class Done(val uri: Uri) : ExportPhase
    data class Failed(val message: String) : ExportPhase
}

data class ExportUiState(
    val project: Project? = null,
    val phase: ExportPhase = ExportPhase.Setup,
    val estimatedBytes: Long = 0,
    val outputSize: Pair<Int, Int> = 0 to 0,
)

@HiltViewModel
class ExportViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ProjectRepository,
    private val pipeline: ExportPipeline,
) : ViewModel() {

    private val id: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { repo.load(id)?.let { publish(it) } }
    }

    private fun publish(p: Project) = _state.update {
        it.copy(
            project = p,
            estimatedBytes = pipeline.estimateBytes(p, p.export.resolution, p.export.fps, p.audio.keepOriginal),
            outputSize = pipeline.outputSize(p, p.export.resolution),
        )
    }

    private fun change(transform: (Project) -> Project) {
        val p = _state.value.project ?: return
        publish(transform(p))
        // Onto the latest saved version, so a chat answer that lands meanwhile isn't overwritten.
        viewModelScope.launch { repo.update(id, touch = false, transform)?.let { if (_state.value.phase is ExportPhase.Setup) publish(it) } }
    }

    fun setResolution(r: Resolution) = change { it.copy(export = it.export.copy(resolution = r)) }
    fun setFps(fps: Int) = change { it.copy(export = it.export.copy(fps = fps)) }
    fun setFillVertical(on: Boolean) = change { it.copy(export = it.export.copy(frame = if (on) com.reelcap.app.data.FrameMode.VERTICAL else com.reelcap.app.data.FrameMode.ORIGINAL)) }
    fun setKeepAudio(on: Boolean) = change { it.copy(audio = it.audio.copy(keepOriginal = on)) }
    fun setVolume(v: Float) = change { it.copy(audio = it.audio.copy(volume = v.coerceIn(0f, 2f))) }

    fun start() {
        val p = _state.value.project ?: return
        if (job?.isActive == true) return
        _state.update { it.copy(phase = ExportPhase.Rendering(0f)) }
        job = viewModelScope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                val uri = pipeline.export(p) { prog -> _state.update { s -> if (s.phase is ExportPhase.Rendering) s.copy(phase = ExportPhase.Rendering(prog)) else s } }
                repo.update(id) { it.copy(status = Status.EXPORTED, lastExportUri = uri.toString()) }?.let { publish(it) }
                _state.update { it.copy(phase = ExportPhase.Done(uri)) }
                com.reelcap.app.analytics.Analytics.timing("Exporting a reel", android.os.SystemClock.elapsedRealtime() - t0)
                com.reelcap.app.analytics.Analytics.event("export_done", p.export.resolution.label)
            } catch (c: CancellationException) {
                // A cancelled render winds down slowly: leave the screen alone if a new one has started.
                if (job == null || job === coroutineContext[Job]) _state.update { it.copy(phase = ExportPhase.Setup) }
                throw c
            } catch (e: ExportFailure) {
                com.reelcap.app.analytics.Analytics.event("export_failed")
                _state.update { it.copy(phase = ExportPhase.Failed(e.message ?: "Export failed.")) }
            } catch (t: Throwable) {
                com.reelcap.app.analytics.Analytics.error(t, "export")
                com.reelcap.app.analytics.Analytics.event("export_failed")
                _state.update { it.copy(phase = ExportPhase.Failed(com.reelcap.app.data.UserErrors.message(t, "Export failed. Try again, or lower the resolution."))) }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(phase = ExportPhase.Setup) }
    }

    fun dismissError() = _state.update { it.copy(phase = ExportPhase.Setup) }

    /** Android 8 and 9 only: saving to the gallery needs storage access, and it was refused. */
    fun storageDenied() = _state.update {
        it.copy(phase = ExportPhase.Failed("Edio needs storage access to save your reel to the gallery. Allow it and try again."))
    }

}
