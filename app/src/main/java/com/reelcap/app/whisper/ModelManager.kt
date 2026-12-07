package com.reelcap.app.whisper

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.reelcap.app.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Downloading(val progress: Float, val downloadedBytes: Long, val totalBytes: Long) : ModelState
    data class Ready(val sizeBytes: Long) : ModelState
    data class Failed(val message: String) : ModelState
}

/** Owns the on-disk Whisper models: state, background download (with resume) and deletion. */
@Singleton
class ModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    val dir: File = File(context.filesDir, "models").apply { mkdirs() }
    private val workManager get() = WorkManager.getInstance(context)

    private val _states = MutableStateFlow(WhisperModel.entries.associateWith { diskState(it) })
    val states: StateFlow<Map<WhisperModel, ModelState>> = _states.asStateFlow()

    init {
        WhisperModel.entries.forEach { model ->
            scope.launch {
                workManager.getWorkInfosForUniqueWorkFlow(workName(model)).collect { infos ->
                    val info = infos.firstOrNull() ?: return@collect
                    when (info.state) {
                        WorkInfo.State.FAILED -> setState(model, ModelState.Failed(info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed. Check your connection and try again."))
                        WorkInfo.State.CANCELLED -> setState(model, diskState(model))
                        WorkInfo.State.SUCCEEDED -> setState(model, diskState(model))
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> if (diskState(model) !is ModelState.Ready) {
                            val partial = partFile(model).length()
                            setState(model, ModelState.Downloading(partial.toFloat() / model.approxBytes, partial, model.approxBytes))
                        }
                        WorkInfo.State.RUNNING -> Unit // progress is reported directly by the worker
                    }
                }
            }
        }
    }

    fun file(model: WhisperModel) = File(dir, model.fileName)
    fun partFile(model: WhisperModel) = File(dir, model.fileName + ".part")
    fun isReady(model: WhisperModel) = _states.value[model] is ModelState.Ready

    private fun diskState(model: WhisperModel): ModelState {
        val f = file(model)
        return if (f.exists() && f.length() > 1_000_000) ModelState.Ready(f.length()) else ModelState.NotDownloaded
    }

    internal fun setState(model: WhisperModel, state: ModelState) = _states.update { it + (model to state) }

    fun download(model: WhisperModel) {
        if (isReady(model)) return
        setState(model, ModelState.Downloading(0f, partFile(model).length(), model.approxBytes))
        workManager.enqueueUniqueWork(workName(model), ExistingWorkPolicy.KEEP, ModelDownloadWorker.request(model))
    }

    fun cancel(model: WhisperModel) {
        workManager.cancelUniqueWork(workName(model))
    }

    fun delete(model: WhisperModel) {
        cancel(model)
        file(model).delete()
        partFile(model).delete()
        setState(model, ModelState.NotDownloaded)
    }

    /** Suspends until [model] is on disk. Starts the download if nothing is in progress. */
    suspend fun awaitReady(model: WhisperModel): File {
        if (!isReady(model)) {
            val s = _states.value[model]
            if (s !is ModelState.Downloading) download(model)
            val final = states.first { val st = it[model]; st is ModelState.Ready || st is ModelState.Failed }[model]
            if (final is ModelState.Failed) throw TranscriptionException(final.message)
        }
        return file(model)
    }

    companion object {
        fun workName(model: WhisperModel) = "model-download-${model.name}"
    }
}
