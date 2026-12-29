package com.reelcap.app.ui.export

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.FrameMode
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.Status
import com.reelcap.app.render.ExportFailure
import com.reelcap.app.render.ExportPipeline
import com.reelcap.app.render.FrameSaver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ExportPhase {
    data object Setup : ExportPhase
    data class Rendering(val progress: Float) : ExportPhase
    /** [smaller]: what came out instead, when the phone couldn't make the quality asked for. */
    data class Done(val uri: Uri, val smaller: Resolution? = null) : ExportPhase
    data class Failed(val message: String) : ExportPhase
}

data class ExportUiState(
    val project: Project? = null,
    val phase: ExportPhase = ExportPhase.Setup,
    val estimatedBytes: Long = 0,
    val outputSize: Pair<Int, Int> = 0 to 0,
    /** One moment of the reel with its captions, drawn the way the export draws it. */
    val cover: Bitmap? = null,
    /** The project was deleted: there is nothing to export. */
    val gone: Boolean = false,
)

@HiltViewModel
class ExportViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    savedState: SavedStateHandle,
    private val repo: ProjectRepository,
    private val pipeline: ExportPipeline,
    private val frames: FrameSaver,
) : ViewModel() {

    private val id: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val p = repo.load(id)
            if (p == null) _state.update { it.copy(gone = true) } else publish(p)
        }
        // The cover again whenever the shape of the reel changes.
        viewModelScope.launch {
            _state.map { it.project }.filterNotNull().distinctUntilChanged { a, b -> a.frameShape == b.frameShape }.collectLatest { p ->
                val cover = try {
                    frames.cover(p)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Throwable) {
                    // Only the preview: the video's own picture stands in for it.
                    com.reelcap.app.analytics.Analytics.error(e, "export cover")
                    null
                }
                _state.update { it.copy(cover = cover) }
            }
        }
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
    fun setFrameShape(mode: FrameMode) = change { it.copy(export = it.export.copy(frame = mode)) }
    fun thumb(): java.io.File = repo.thumbFile(id)
    fun setKeepAudio(on: Boolean) = change { it.copy(audio = it.audio.copy(keepOriginal = on)) }
    fun setVolume(v: Float) = change { it.copy(audio = it.audio.copy(volume = v.coerceIn(0f, 2f))) }

    fun start() {
        val p = _state.value.project ?: return
        if (job?.isActive == true) return
        _state.update { it.copy(phase = ExportPhase.Rendering(0f)) }
        val status = com.reelcap.app.work.ExportStatus.Now(id, p.name)
        com.reelcap.app.work.ExportStatus.now.value = status
        com.reelcap.app.work.ExportKeepAlive.start(context)
        job = viewModelScope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                val (uri, made) = pipeline.export(p) { prog ->
                    status.progress = prog
                    _state.update { s -> if (s.phase is ExportPhase.Rendering) s.copy(phase = ExportPhase.Rendering(prog)) else s }
                }
                repo.update(id) { it.copy(status = Status.EXPORTED, lastExportUri = uri.toString()) }?.let { publish(it) }
                _state.update { it.copy(phase = ExportPhase.Done(uri, made.takeIf { m -> m != p.export.resolution })) }
                com.reelcap.app.work.ExportKeepAlive.announce(context, p.name, repo.thumbFile(id), done = true)
                com.reelcap.app.analytics.Analytics.timing("Exporting a reel", android.os.SystemClock.elapsedRealtime() - t0)
                com.reelcap.app.analytics.Analytics.event("export_done", p.export.resolution.label)
            } catch (c: CancellationException) {
                // A cancelled render winds down slowly: leave the screen alone if a new one has started.
                if (job == null || job === coroutineContext[Job]) _state.update { it.copy(phase = ExportPhase.Setup) }
                throw c
            } catch (e: ExportFailure) {
                com.reelcap.app.analytics.Analytics.event("export_failed", (e.cause as? androidx.media3.transformer.ExportException)?.errorCodeName)
                _state.update { it.copy(phase = ExportPhase.Failed(e.message ?: "Export failed.")) }
                com.reelcap.app.work.ExportKeepAlive.announce(context, p.name, repo.thumbFile(id), done = false)
            } catch (t: Throwable) {
                com.reelcap.app.analytics.Analytics.error(t, "export")
                com.reelcap.app.analytics.Analytics.event("export_failed")
                _state.update { it.copy(phase = ExportPhase.Failed(com.reelcap.app.data.UserErrors.message(t, "Export failed. Try again, or lower the resolution."))) }
                com.reelcap.app.work.ExportKeepAlive.announce(context, p.name, repo.thumbFile(id), done = false)
            } finally {
                com.reelcap.app.work.ExportStatus.end(status)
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
