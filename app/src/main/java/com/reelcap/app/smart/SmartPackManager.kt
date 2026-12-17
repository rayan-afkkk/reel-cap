package com.reelcap.app.smart

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.reelcap.app.di.AppScope
import com.reelcap.app.whisper.ModelState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Owns the Smart edit download: state, background download (with resume) and deletion. */
@Singleton
class SmartPackManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    val dir: File = File(context.filesDir, "models").apply {
        mkdirs()
        SmartPack.OLD_FILES.forEach { File(this, it).delete() }
    }
    private val workManager get() = WorkManager.getInstance(context)

    val file: File get() = File(dir, SmartPack.FILE_NAME)
    val partFile: File get() = File(dir, SmartPack.FILE_NAME + ".part")

    private val _state = MutableStateFlow(diskState())
    val state: StateFlow<ModelState> = _state.asStateFlow()

    init {
        scope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(WORK).collect { infos ->
                val info = infos.firstOrNull() ?: return@collect
                when (info.state) {
                    WorkInfo.State.FAILED -> set(ModelState.Failed(info.outputData.getString(SmartPackWorker.KEY_ERROR) ?: "Download failed. Check your connection and try again."))
                    WorkInfo.State.CANCELLED, WorkInfo.State.SUCCEEDED -> set(diskState())
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> if (diskState() !is ModelState.Ready) {
                        val partial = partFile.length()
                        set(ModelState.Downloading(partial.toFloat() / SmartPack.APPROX_BYTES, partial, SmartPack.APPROX_BYTES))
                    }
                    WorkInfo.State.RUNNING -> Unit
                }
            }
        }
    }

    val isReady: Boolean get() = _state.value is ModelState.Ready

    private fun diskState(): ModelState =
        if (looksValid(file)) ModelState.Ready(file.length()) else ModelState.NotDownloaded

    internal fun set(s: ModelState) { _state.value = s }

    fun download() {
        if (isReady) return
        set(ModelState.Downloading(0f, partFile.length(), SmartPack.APPROX_BYTES))
        workManager.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, SmartPackWorker.request())
    }

    fun cancel() = workManager.cancelUniqueWork(WORK)

    fun delete() {
        cancel()
        file.delete(); partFile.delete()
        set(ModelState.NotDownloaded)
    }

    companion object {
        const val WORK = "smart-pack-download"

        /** GGUF files start with the ASCII bytes "GGUF". */
        private val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46)

        /** True if [f] looks like a complete Smart edit file, not a cut-off download or a Wi-Fi sign-in page. */
        fun looksValid(f: File): Boolean {
            if (!f.exists() || f.length() < SmartPack.APPROX_BYTES / 2) return false
            val head = ByteArray(4)
            val read = runCatching { f.inputStream().use { it.read(head) } }.getOrDefault(-1)
            return read == 4 && head.contentEquals(GGUF_MAGIC)
        }
    }
}
