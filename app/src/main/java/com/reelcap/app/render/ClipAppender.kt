package com.reelcap.app.render

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.reelcap.app.audio.AudioAnalysis
import com.reelcap.app.audio.AudioDecoder
import com.reelcap.app.audio.MusicDetector
import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.caption.GraphicDetector
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.UserFacingException
import com.reelcap.app.whisper.ModelManager
import com.reelcap.app.whisper.WhisperEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A clip that was added, and whether its music had to be taken out first. */
data class AppendResult(val project: Project, val musicRemoved: Boolean)

/**
 * Adds another video to the end of a project. A clip with music has the music taken out first (the
 * voice stays), since Edio is for voice videos only. The two are joined into one source file (the new clip
 * fitted to the first one's frame), then only the new part is captioned, so every edit already made
 * stays where it is. The new part becomes its own clip, ready to be moved or trimmed.
 */
@Singleton
class ClipAppender @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val settings: SettingsRepository,
    private val models: ModelManager,
    private val whisper: WhisperEngine,
) {
    /** [onProgress] gets 0..1 and what is happening, in words. Returns the updated, saved project. */
    suspend fun append(id: String, uri: Uri, onProgress: (Float, String) -> Unit): AppendResult = withContext(Dispatchers.Default) {
        val p0 = repo.load(id) ?: throw UserFacingException("This project was deleted.")
        val dir = repo.dir(id)
        val added = File(dir, "added.mp4")
        val joined = File(dir, "source.joined.mp4")
        val cleaned = File(dir, "added.voice.mp4")
        try {
            // 1. Copy the clip in.
            onProgress(0f, "Adding your clip")
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input -> added.outputStream().use { input.copyTo(it, 1 shl 16) } }
                    ?: throw UserFacingException("Edio couldn't open this video. Pick it again from your gallery.")
            }
            val addedMs = durationOf(added)
            if (addedMs < 500) throw UserFacingException("This clip is too short to add.")

            // 2. Its sound: Edio only edits voice, so music in the clip is taken out (the voice stays).
            onProgress(0.05f, "Checking the sound")
            var newPcm = if (hasAudio(added)) AudioDecoder.decode(added) { f -> onProgress(0.05f + f * 0.1f, "Checking the sound") } else FloatArray(0)
            val music = MusicDetector.analyze(context, newPcm)
            var clip = added
            var musicRemoved = false
            if (music?.hasMusic == true) {
                if (!com.reelcap.app.update.Live.current.flags.musicRemoval) throw UserFacingException("This clip has music. Edio only edits voice videos.")
                onProgress(0.15f, "Removing the music")
                com.reelcap.app.audio.VoiceModels.ensure(context) { f -> onProgress(0.15f + f * 0.04f, "One-time setup") }
                val hi = AudioDecoder.decode(added, com.reelcap.app.audio.VoiceIsolator.SAMPLE_RATE) { f -> onProgress(0.19f + f * 0.02f, "Removing the music") }
                val voice = com.reelcap.app.audio.VoiceIsolator(com.reelcap.app.audio.VoiceModels.vocals(context), com.reelcap.app.audio.VoiceModels.accompaniment(context)).use { iso ->
                    iso.isolate(hi) { f -> onProgress(0.21f + f * 0.1f, "Removing the music") }
                }
                AudioReplacer.replace(added, voice, com.reelcap.app.audio.VoiceIsolator.SAMPLE_RATE, cleaned) { f -> onProgress(0.31f + f * 0.04f, "Removing the music") }
                clip = cleaned
                musicRemoved = true
                newPcm = AudioDecoder.decode(cleaned)
                com.reelcap.app.analytics.Analytics.event("clip_music_removed")
            }

            // 3. Join the two videos into one.
            val joinFrom = if (musicRemoved) 0.35f else 0.15f
            onProgress(joinFrom, "Joining the videos")
            join(repo.sourceFile(id), clip, joined, p0) { f -> onProgress(joinFrom + f * (0.6f - joinFrom), "Joining the videos") }
            val source = repo.sourceFile(id)
            withContext(Dispatchers.IO) {
                if (!joined.renameTo(source)) {
                    source.delete()
                    if (!joined.renameTo(source)) throw UserFacingException("Couldn't save the video.")
                }
            }
            val (newMs, w, h) = metadataOf(source)
            // The joined file is upright: say so now, so the project matches its video even if this stops here.
            repo.update(id) { it.copy(width = w, height = h, rotation = 0, sizeBytes = source.length(), track = null, effects = it.effects.copy(follow = false)) }

            // 4. The sound of the whole video, with the new clip's after the old (which keeps its timing).
            val offset = p0.durationMs
            val rate = AudioDecoder.SAMPLE_RATE
            val oldPcm = AudioAnalysis.readFloats(repo.pcmFile(id)) ?: AudioDecoder.decode(source)
            val pcm = FloatArray(((offset + addedMs) * rate / 1000).toInt())
            System.arraycopy(oldPcm, 0, pcm, 0, minOf(oldPcm.size, (offset * rate / 1000).toInt(), pcm.size))
            val at = (offset * rate / 1000).toInt()
            System.arraycopy(newPcm, 0, pcm, at, minOf(newPcm.size, pcm.size - at).coerceAtLeast(0))
            AudioAnalysis.writeFloats(repo.pcmFile(id), pcm)
            AudioAnalysis.writeFloats(repo.waveformFile(id), AudioAnalysis.waveform(pcm))

            // 5. Captions for the new part only.
            val s = settings.current()
            val words = if (newPcm.size < rate / 2) emptyList() else {
                onProgress(0.62f, "Writing captions")
                val model = models.awaitReady(s.model)
                whisper.transcribe(newPcm, model, p0.language, p0.script) { f -> onProgress(0.62f + f * 0.33f, "Writing captions") }
                    .words.map { it.copy(startMs = it.startMs + offset, endMs = it.endMs + offset) }
            }
            onProgress(0.96f, "Finishing")
            val latest = repo.load(id) ?: p0
            val keyed = AudioAnalysis.annotateRms(pcm, words)
            val groups = EmphasisDetector.markKeys(CaptionGrouper.group(keyed, latest.style.wordsPerLine))
            val newWords = groups.flatMap { it.words }
            val allWords = latest.groups.flatMap { it.words } + newWords
            val end = maxOf(newMs, offset + addedMs)
            val next = latest.copy(
                durationMs = end,
                width = w, height = h, rotation = 0,
                sizeBytes = source.length(),
                words = latest.words + newWords,
                groups = (latest.groups + groups).sortedBy { it.startMs },
                silences = AudioAnalysis.detectSilences(pcm, s.silenceThresholdDb, allWords, tight = latest.tightPacing),
                zooms = if (latest.autoZoom) (latest.zooms + EmphasisDetector.autoZooms(groups)).sortedBy { it.atMs } else latest.zooms,
                graphics = if (latest.autoGraphics) (latest.graphics + GraphicDetector.detectAll(newWords)).sortedBy { it.atMs } else latest.graphics,
                // The video's end now is the new clip's end; the new clip is a clip of its own and plays last.
                trim = latest.trim?.let { t -> if (t.endMs >= offset - 50) t.copy(endMs = end) else Segment(t.startMs, end) }
                    ?.takeUnless { it.startMs <= 0 },
                splits = (latest.splits + offset + listOfNotNull(latest.trim?.takeIf { it.endMs < offset - 50 }?.endMs)).distinct().sorted(),
                removed = latest.removed + listOfNotNull(latest.trim?.takeIf { it.endMs < offset - 50 }?.let { Segment(it.endMs, offset) }),
                order = if (latest.order.isEmpty()) emptyList() else latest.orderedClips().map { it.startMs } + offset,
                // The face positions were found in the old video; camera follow looks again when turned on.
                track = null,
                effects = latest.effects.copy(follow = false),
            ).withDerived()
            repo.save(next)
            onProgress(1f, "Clip added")
            com.reelcap.app.analytics.Analytics.event("clip_added", "${addedMs / 1000}s")
            AppendResult(next, musicRemoved)
        } catch (e: CancellationException) {
            throw e
        } finally {
            added.delete()
            joined.delete()
            cleaned.delete()
        }
    }

    private suspend fun join(first: File, second: File, out: File, p: Project, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        // The first video's frame, upright, at most 1080 on its short side.
        var w = p.displayWidth.coerceAtLeast(2)
        var h = p.displayHeight.coerceAtLeast(2)
        val scale = minOf(1f, 1080f / minOf(w, h))
        w = ((w * scale).toInt() / 2) * 2
        h = ((h * scale).toInt() / 2) * 2
        val fit = Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        fun item(f: File) = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), listOf(fit)))
            .build()
        val composition = Composition.Builder(EditedMediaItemSequence(listOf(item(first), item(second))))
            .experimentalSetForceAudioTrack(true)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate((w.toLong() * h * 30 * 0.2).toInt().coerceIn(4_000_000, 20_000_000)).build())
            .setEnableFallback(true)
            .build()
        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(exportException)
                }
            })
            .build()
        transformer.start(composition, out.absolutePath)
        coroutineScope {
            val poller = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    delay(200)
                }
            }
            try {
                done.await()
            } catch (c: CancellationException) {
                transformer.cancel()
                throw c
            } catch (e: ExportException) {
                throw UserFacingException("Couldn't join these videos. Try a different clip.", e)
            } finally {
                poller.cancel()
            }
        }
    }

    private fun durationOf(f: File): Long = metadataOf(f).first

    /** Duration, then upright width and height. */
    private fun metadataOf(f: File): Triple<Long, Int, Int> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (w == 0 || h == 0) throw UserFacingException("This file isn't a video Edio can add.")
            if (rot % 180 == 0) Triple(ms, w, h) else Triple(ms, h, w)
        } catch (e: RuntimeException) {
            if (e is UserFacingException) throw e
            throw UserFacingException("This file isn't a video Edio can add.", e)
        } finally {
            r.release()
        }
    }

    private fun hasAudio(file: File): Boolean {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } catch (_: Exception) {
            false
        } finally {
            ex.release()
        }
    }
}
