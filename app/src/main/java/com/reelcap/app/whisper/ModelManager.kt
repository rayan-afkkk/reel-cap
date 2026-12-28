package com.reelcap.app.whisper

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.reelcap.app.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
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
                        // A failure from an earlier day is still listed; a good file on the phone wins over it.
                        WorkInfo.State.FAILED -> if (diskState(model) is ModelState.Ready) setState(model, diskState(model)) else setState(model, ModelState.Failed(info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Setup failed. Check your connection and try again."))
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

    fun file(model: WhisperModel): File {
        val now = File(dir, model.fileName)
        val old = model.oldFileName?.let { File(dir, it) } ?: return now
        return if (!looksValid(now, model) && looksValid(old, model)) old else now
    }

    /** Whether the file of [model] isn't the one that was meant to be downloaded. The older, larger one has another size and is fine. */
    fun damaged(model: WhisperModel): Boolean = file(model).let { it.name == model.fileName && it.length() != model.approxBytes }

    /** Where a download of it goes. */
    fun target(model: WhisperModel) = File(dir, model.fileName)
    fun partFile(model: WhisperModel) = File(dir, model.fileName + ".part")
    fun isReady(model: WhisperModel) = _states.value[model] is ModelState.Ready

    private fun diskState(model: WhisperModel): ModelState {
        val f = file(model)
        return if (looksValid(f, model)) ModelState.Ready(f.length()) else ModelState.NotDownloaded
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
        target(model).delete()
        model.oldFileName?.let { File(dir, it).delete() }
        partFile(model).delete()
        setState(model, ModelState.NotDownloaded)
    }

    /** Suspends until [model] is on disk. Starts the download if nothing is in progress. */
    suspend fun awaitReady(model: WhisperModel): File {
        if (!isReady(model)) {
            val s = _states.value[model]
            if (s !is ModelState.Downloading) download(model)
            val final = finalState(model)
            if (final is ModelState.Failed) throw TranscriptionException(final.message)
        }
        return file(model)
    }

    /**
     * Waits for the setup to finish either way. Cancelling it in Settings used to leave a video waiting forever:
     * now it counts as stopped once it stays cancelled (an older entry can flash by while a new one starts).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private suspend fun finalState(model: WhisperModel): ModelState = states.map { it[model] }.distinctUntilChanged()
        .transformLatest { st ->
            when (st) {
                is ModelState.Ready, is ModelState.Failed -> emit(st)
                is ModelState.NotDownloaded, null -> { delay(3_000); emit(ModelState.Failed("Caption setup was cancelled. Try again to finish this video.")) }
                is ModelState.Downloading -> Unit
            }
        }.first()

    companion object {
        /** whisper.cpp model files start with the GGML magic number, stored little-endian. */
        private val GGML_MAGIC = byteArrayOf(0x6c, 0x6d, 0x67, 0x67)

        /**
         * True if [f] looks like a complete caption engine file. Catches a Wi-Fi login page or a cut-off
         * download saved in its place, which would otherwise break captions until reinstalling.
         */
        fun looksValid(f: File, model: WhisperModel): Boolean {
            if (!f.exists() || f.length() < model.approxBytes / 2) return false
            val head = ByteArray(4)
            val read = runCatching { f.inputStream().use { it.read(head) } }.getOrDefault(-1)
            return read == 4 && head.contentEquals(GGML_MAGIC)
        }

        fun workName(model: WhisperModel) = "model-download-${model.name}"
    }
}
