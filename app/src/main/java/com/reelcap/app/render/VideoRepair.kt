package com.reelcap.app.render

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.effect.Presentation
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.UserErrors
import com.reelcap.app.data.UserFacingException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Some videos could be captioned but not played: Android reads their sound, while the player can't jump in them (saved in
 * pieces, by some recorders and downloads) or the phone's video chip won't take them. The preview and the export then both
 * stopped, after all the waiting. This finds out by really showing one frame from inside the video, the way every cut
 * does, and writes the video again in a plain form when that fails.
 */
@Singleton
class VideoRepair @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
) {
    private val oneAtATime = Mutex()

    /**
     * True when the video of project [id] didn't play and was written again. False when nothing is wrong with it.
     * Throws a [UserFacingException] when it doesn't play and nothing helps.
     */
    suspend fun fix(id: String, onStart: suspend () -> Unit = {}, onProgress: (Float) -> Unit = {}): Boolean = oneAtATime.withLock {
        val p = repo.load(id) ?: return@withLock false
        val source = repo.sourceFile(id)
        if (!source.exists() || p.durationMs <= 0) return@withLock false
        // Asked twice: another app can have the phone's video chip for a moment.
        val why = whyNot(source, p.durationMs)?.let { delay(1_000); whyNot(source, p.durationMs) } ?: return@withLock false
        android.util.Log.w("EdioVideo", "This video doesn't play: $why")
        Analytics.event("video_refused", why)
        onStart()
        val dir = repo.dir(id)
        if (dir.usableSpace in 1 until source.length() + 100L * 1024 * 1024) {
            throw UserFacingException("Your phone needs about ${com.reelcap.app.util.Format.bytes(source.length() + 100L * 1024 * 1024)} free to open this video. Free up some space and try again.")
        }
        val plain = File(dir, "source.plain.mp4")
        val ways: List<Pair<String, suspend () -> Unit>> = listOf(
            // The same picture and sound in a tidy file: quick, and nothing is lost.
            "copied" to { PlainCopy.write(source, plain, onProgress) },
            "written again" to { writeAgain(p, source, plain, onProgress) },
        )
        try {
            for ((name, way) in ways) {
                plain.delete()
                try {
                    way()
                    withContext(Dispatchers.IO) { checkLength(plain, p.durationMs) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (UserErrors.isNoSpace(e)) throw e
                    android.util.Log.w("EdioVideo", "Not $name", e)
                    continue
                }
                val still = whyNot(plain, p.durationMs)
                if (still != null) { android.util.Log.w("EdioVideo", "$name, but: $still"); continue }
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    val (w, h, turn) = shapeOf(plain)
                    if (!swapFile(plain, source)) throw UserFacingException("Couldn't save the video. Free up some space and try again.")
                    repo.update(id, touch = false) { it.copy(width = w, height = h, rotation = turn, sizeBytes = source.length()) }
                }
                android.util.Log.i("EdioVideo", "$name: it plays now")
                Analytics.event("video_repaired", name)
                return@withLock true
            }
        } finally {
            plain.delete()
        }
        Analytics.event("video_unplayable", why)
        throw UserFacingException("Your phone can't play this kind of video, so Edio can't edit it. Save it as a normal MP4 (1080p) in your camera or gallery app, then pick that one.")
    }

    /** Why [video] can't be played from the middle, or null when it can (or when there was no answer in time). */
    private suspend fun whyNot(video: File, durationMs: Long): String? = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<String?>()
        val screen = SurfaceTexture(false)
        val surface = Surface(screen)
        val player = localPlayer(context, 8).build()
        try {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            player.setVideoSurface(surface)
            player.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { answer.complete(null) }
                override fun onPlayerError(error: PlaybackException) {
                    // From 2000 to 4999: reading the file, making sense of it, decoding it.
                    answer.complete(if (error.errorCode in 2000..4999) "${error.errorCodeName}: ${rootOf(error).javaClass.simpleName}" else null)
                }
                override fun onTracksChanged(tracks: Tracks) {
                    if (!tracks.isEmpty && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) answer.complete("no decoder for this picture")
                }
            })
            player.setMediaItem(
                MediaItem.Builder().setUri(Uri.fromFile(video)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs((durationMs / 3).coerceIn(1, 2_000)).build(),
                ).build(),
            )
            player.prepare()
            withTimeoutOrNull(WAIT_MS) { answer.await() }
        } finally {
            player.release()
            surface.release()
            screen.release()
        }
    }

    private fun rootOf(e: Throwable): Throwable = generateSequence(e) { t -> t.cause?.takeIf { it !== t } }.take(8).last()

    /** The picture decoded and saved again as plain H.264, up to 1080p. */
    private suspend fun writeAgain(p: Project, source: File, out: File, onProgress: (Float) -> Unit) {
        val scale = minOf(1f, 1080f / minOf(p.displayWidth, p.displayHeight).coerceAtLeast(1))
        val (w, h) = EncoderSize.of(((p.displayWidth * scale).toInt() / 2 * 2).coerceAtLeast(2), ((p.displayHeight * scale).toInt() / 2 * 2).coerceAtLeast(2))
        rewriteVideo(
            context, source, out, listOf(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)),
            (w.toLong() * h * 30 * 0.25).toInt().coerceIn(5_000_000, 20_000_000), 1f, onProgress,
        )
    }

    private fun shapeOf(file: File): Triple<Int, Int, Int> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            fun number(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
            return Triple(number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
        } finally {
            runCatching { r.release() }
        }
    }

    private companion object {
        /** A big video on a slow phone can take a few seconds to show its first frame. */
        const val WAIT_MS = 10_000L
    }
}
