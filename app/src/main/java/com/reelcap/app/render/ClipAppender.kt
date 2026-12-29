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
import com.reelcap.app.audio.PauseFinder
import com.reelcap.app.audio.SpeechMap
import com.reelcap.app.audio.MusicDetector
import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.caption.GraphicDetector
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.UserFacingException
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

/**
 * Puts [from] in place of [to] without ever being without a video: the old file is only removed once
 * the new one is in. False (and nothing changed) if the phone wouldn't move it.
 */
internal fun swapFile(from: File, to: File): Boolean {
    if (from.renameTo(to)) return true
    val backup = File(to.parentFile, to.name + ".old").apply { delete() }
    if (!to.renameTo(backup)) return false
    if (from.renameTo(to)) { backup.delete(); return true }
    backup.renameTo(to)
    return false
}

/** [action] with [clip] behind it: one part when it goes straight on from the last. */
internal fun withAction(action: List<Segment>, clip: Segment): List<Segment> {
    val last = action.maxByOrNull { it.endMs } ?: return listOf(clip)
    return if (last.endMs >= clip.startMs - 500) action - last + Segment(last.startMs, clip.endMs) else action + clip
}

/** A clip that was added, and whether its music had to be taken out first. */
data class AppendResult(val project: Project, val musicRemoved: Boolean, val captioned: Boolean = true)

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
    private val captioner: com.reelcap.app.whisper.Captioner,
    private val pauses: PauseFinder,
    private val backdrops: Backdrops,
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
                // The clip, then both videos joined, sit next to the original while this runs.
                val clipBytes = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull()?.coerceAtLeast(0) ?: 0L
                val need = clipBytes * 2 + repo.sourceFile(id).length() + 100L * 1024 * 1024
                if (dir.usableSpace in 1 until need) {
                    throw UserFacingException("Your phone needs about ${com.reelcap.app.util.Format.bytes(need)} free to add this clip. Free up some space and try again.")
                }
                context.contentResolver.openInputStream(uri)?.use { input -> added.outputStream().use { input.copyTo(it, 1 shl 16) } }
                    ?: throw UserFacingException("Edio couldn't open this video. Pick it again from your gallery.")
            }
            val addedMs = durationOf(added)
            if (addedMs < 500) throw UserFacingException("This clip is too short to add.")
            if (p0.durationMs + addedMs > ProjectRepository.maxVideoMs) {
                throw UserFacingException("With this clip the video would be over ${ProjectRepository.maxVideoMs / 60_000} minutes, the longest Edio can edit. Pick a shorter one.")
            }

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
                val voice = com.reelcap.app.audio.VoiceIsolator(com.reelcap.app.audio.VoiceModels.file(context)).use { iso ->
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
            backdrops.pausedFor { joinAnyWay(repo.sourceFile(id), clip, joined, p0) { f -> onProgress(joinFrom + f * (0.6f - joinFrom), "Joining the videos") } }
            val source = repo.sourceFile(id)
            val (newMs, w, h) = metadataOf(joined)
            val offset = p0.durationMs
            val end = maxOf(newMs, offset + addedMs)
            // From here the video has the new clip in it, so the project says so in the same breath (Cancel
            // can't come between the two): if captioning stops or fails, the clip is still there without captions.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                if (!swapFile(joined, source)) throw UserFacingException("Couldn't save the video.")
                repo.update(id) { withClip(it, offset, end, w, h, source.length()) }
            }

            // 4. The sound of the whole video, with the new clip's after the old (which keeps its timing).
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
            var captioned = true
            val words = if (newPcm.size < rate / 2) emptyList() else {
                onProgress(0.62f, "Writing captions")
                try {
                    var doing = "Writing captions"
                    captioner.write(newPcm, p0.language, p0.script, s.model, musicRemoved, { doing = it }) { f -> onProgress(0.62f + f * 0.33f, doing) }
                        .words.map { it.copy(startMs = it.startMs + offset, endMs = it.endMs + offset) }
                } catch (e: com.reelcap.app.whisper.TranscriptionException) {
                    // The clip itself is in: keep it, and say the captions are missing.
                    com.reelcap.app.analytics.Analytics.error(e, "clip captions")
                    captioned = false
                    emptyList()
                }
            }
            onProgress(0.96f, "Finishing")
            val latest = repo.load(id) ?: throw UserFacingException("This project was deleted.")
            val strength = PauseFinder.strength(s.silenceThresholdDb)
            val speech = pauses.listen(id, pcm, cleaned = musicRemoved || p0.musicRemoved)
            val keyed = AudioAnalysis.annotateRms(pcm, speech.fit(words))
            val groups = EmphasisDetector.markKeys(CaptionGrouper.group(keyed, latest.style.wordsPerLine))
            val newWords = groups.flatMap { it.words }
            val allWords = latest.groups.flatMap { it.words } + newWords
            // A clip of a game, a view or a hand at work has little talking or none: its own quiet is not a pause to cut.
            val action = newWords.isEmpty() || SpeechMap.of(newPcm, pauses.hear(newPcm), strength).let { alone ->
                val own = alone.pauses(latest.tightPacing, strength, tuning = PauseFinder.pacing(), videoMs = addedMs)
                PauseFinder.keepsAction(alone, own, addedMs, musicRemoved, face = true)
            }
            val next = latest.copy(
                words = latest.words + newWords,
                action = if (action) withAction(latest.action, Segment(offset, end)) else latest.action,
                groups = (latest.groups + groups).sortedBy { it.startMs },
                silences = pauses.listen(id, pcm, strength, musicRemoved || p0.musicRemoved)
                    .pauses(latest.tightPacing, strength, allWords, PauseFinder.pacing(), latest.durationMs),
                zooms = if (latest.autoZoom) (latest.zooms + EmphasisDetector.autoZooms(groups, latest.titlesOn)).sortedBy { it.atMs } else latest.zooms,
                graphics = (latest.graphics + GraphicDetector.forProject(latest, newWords)).sortedBy { it.atMs },
            ).withDerived()
            repo.save(next)
            onProgress(1f, "Clip added")
            com.reelcap.app.analytics.Analytics.event("clip_added", "${addedMs / 1000}s")
            AppendResult(next, musicRemoved, captioned)
        } catch (e: CancellationException) {
            throw e
        } finally {
            added.delete()
            joined.delete()
            cleaned.delete()
        }
    }

    /** [p] with the joined video: longer, and the added part a clip of its own that plays last. */
    private fun withClip(p: Project, offset: Long, end: Long, w: Int, h: Int, bytes: Long): Project = p.copy(
        durationMs = end,
        width = w, height = h, rotation = 0,
        sizeBytes = bytes,
        // The video's end now is the new clip's end.
        trim = p.trim?.let { t -> if (t.endMs >= offset - 50) t.copy(endMs = end) else Segment(t.startMs, end) }
            ?.takeUnless { it.startMs <= 0 },
        splits = (p.splits + offset + listOfNotNull(p.trim?.takeIf { it.endMs < offset - 50 }?.endMs)).distinct().sorted(),
        removed = p.removed + listOfNotNull(p.trim?.takeIf { it.endMs < offset - 50 }?.let { Segment(it.endMs, offset) }),
        order = if (p.order.isEmpty()) emptyList() else p.orderedClips().map { it.startMs } + offset,
        // The face positions were found in the old video; camera follow looks again when turned on.
        track = null,
        effects = p.effects.copy(follow = false),
    ).withDerived()

    private suspend fun joinAnyWay(first: File, second: File, out: File, p: Project, onProgress: (Float) -> Unit) = try {
        // The clip that comes in is the one Edio doesn't know yet.
        openAnyWay(context, if (withContext(Dispatchers.IO) { isHdr(context, first) }) first else second) { way ->
            out.delete()
            join(first, second, out, p, way, onProgress)
        }
    } catch (e: ExportException) {
        throw UserFacingException("Couldn't join these videos. Try a different clip.", e)
    }

    private suspend fun join(first: File, second: File, out: File, p: Project, way: Opening, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        // The first video's frame, upright, at most 1080 on its short side.
        var w = p.displayWidth.coerceAtLeast(2)
        var h = p.displayHeight.coerceAtLeast(2)
        val scale = minOf(1f, 1080f / minOf(w, h))
        w = ((w * scale).toInt() / 2) * 2
        h = ((h * scale).toInt() / 2) * 2
        EncoderSize.of(w, h).let { (ew, eh) -> w = ew; h = eh }
        fun item(f: File, fills: Boolean) = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), listOf(
                Presentation.createForWidthAndHeight(w, h, if (fills) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT),
            )))
            .build()
        val (secondW, secondH) = withContext(Dispatchers.IO) { metadataOf(second) }.let { (_, a, b) -> a to b }
        val both = listOf(
            item(first, EncoderSize.sameShape(p.displayWidth, p.displayHeight, w, h)),
            item(second, EncoderSize.sameShape(secondW, secondH, w, h)),
        )
        val composition = Composition.Builder(EditedMediaItemSequence(both))
            .experimentalSetForceAudioTrack(true)
            .setHdrMode(way.hdr)
            .build()
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate((w.toLong() * h * 30 * 0.2).toInt().coerceIn(4_000_000, 20_000_000)).build())
            .setEnableFallback(true)
            .build()
        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .withAnyDecoder(context, way.software)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
            .setMaxDelayBetweenMuxerSamplesMs(ExportPipeline.MAX_WAIT_MS)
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
