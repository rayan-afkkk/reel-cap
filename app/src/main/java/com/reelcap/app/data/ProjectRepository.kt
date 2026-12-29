package com.reelcap.app.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.reelcap.app.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Projects are JSON files in filesDir/projects/<id>/project.json, next to their media. */
@Singleton
class ProjectRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    // coerceInputValues: a value this version doesn't know (from a newer or older Edio) falls back to its default
    // instead of making the whole project unreadable.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false; coerceInputValues = true }
    private val writeLock = Mutex()
    /** Held across a whole [update], so two of them at once can't undo each other. */
    private val updateLock = Mutex()
    /** Projects deleted in this run: a late save from a worker or an editor must not bring one back. */
    private val deleted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _projects = MutableStateFlow<List<Project>?>(null)
    /** All projects, newest first. Null until the first load completes. */
    val projects: StateFlow<List<Project>?> = _projects.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { reload() }
    }

    fun dir(id: String) = File(root, id)
    fun sourceFile(id: String) = File(dir(id), "source.mp4")
    /** The video with another background behind the person (render/Backdrops makes it), whether or not it is there yet. */
    fun backdropFile(p: Project): File? = p.backdrop?.let { File(dir(p.id), "$BACKDROP${it.key(sourceFile(p.id).length(), p.durationMs)}.mp4") }
    /** The video as it looks now: with its new background once that is made, otherwise as filmed. */
    fun videoFile(p: Project): File = backdropFile(p)?.takeIf { it.length() > 0 } ?: sourceFile(p.id)
    fun picturesDir(id: String) = File(dir(id), "pictures")
    fun pictureFile(id: String, name: String) = File(picturesDir(id), name)
    fun thumbFile(id: String) = File(dir(id), "thumb.jpg")
    fun waveformFile(id: String) = File(dir(id), "waveform.bin")
    fun pcmFile(id: String) = File(dir(id), "audio.pcm")
    /** Where the voice detector heard talking (see PauseFinder). */
    fun voiceFile(id: String) = File(dir(id), "voice.bin")
    fun brollDir(id: String) = File(dir(id), "broll")
    fun brollFile(projectId: String, b: BRoll) = File(brollDir(projectId), b.file)
    /** Named after the file, so a duplicate shows its picture too. */
    fun brollThumb(projectId: String, b: BRoll) = File(brollDir(projectId), "${b.file.substringBeforeLast('.')}_thumb.jpg")

    /** Copies a picked photo or video into the project and reads what the editor needs. */
    suspend fun importBRoll(projectId: String, uri: Uri): BRoll = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val isVideo = mime.startsWith("video") || (mime.isEmpty() && uri.toString().lowercase().let { it.endsWith(".mp4") || it.endsWith(".mov") })
        val bid = UUID.randomUUID().toString().take(12)
        val ext = if (isVideo) "mp4" else "img"
        val dir = brollDir(projectId).apply { mkdirs() }
        val out = File(dir, "$bid.$ext")
        resolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it, 1 shl 16) } }
            ?: throw UserFacingException("Couldn't read that file.")
        val thumbFile = File(dir, "${bid}_thumb.jpg")
        if (isVideo) {
            val r = android.media.MediaMetadataRetriever()
            try {
                try {
                    r.setDataSource(out.absolutePath)
                } catch (e: RuntimeException) {
                    out.delete()
                    throw UserFacingException("That video couldn't be read.", e)
                }
                val dur = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (dur <= 0 || w <= 0) { out.delete(); throw UserFacingException("That video couldn't be read.") }
                runCatching { frameAt(r, 0, 360) }.getOrNull()?.let { saveThumb(it, thumbFile) }
                val (dw, dh) = if (rot % 180 == 0) w to h else h to w
                BRoll(bid, BRollKind.VIDEO, out.name, mediaDurationMs = dur, width = dw, height = dh)
            } finally {
                r.release()
            }
        } else {
            val bmp = BRollImages.decode(out, 360) ?: run { out.delete(); throw UserFacingException("That photo couldn't be read.") }
            saveThumb(bmp, thumbFile)
            val (w, h) = BRollImages.size(out)
            BRoll(bid, BRollKind.IMAGE, out.name, width = w, height = h)
        }
    }

    /** Copies a photo or logo the person picked into the project. It isn't on the video yet: see [Project.pictures]. */
    suspend fun importPicture(projectId: String, uri: Uri): Picture = withContext(Dispatchers.IO) {
        val dir = picturesDir(projectId).apply { mkdirs() }
        val out = File(dir, "${UUID.randomUUID().toString().take(12)}.img")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it, 1 shl 16) } }
                ?: throw UserFacingException("Couldn't read that picture.")
            val (w, h) = BRollImages.size(out)
            val small = (if (w > 0 && h > 0) BRollImages.decode(out, 160) else null) ?: throw UserFacingException("That picture couldn't be read. Try another one.")
            Picture(out.name, w, h, seeThrough = BRollImages.seeThrough(small))
        } catch (e: Exception) {
            out.delete()
            throw e
        }
    }

    private fun saveThumb(src: Bitmap, file: File) {
        val scaled = scaleDown(src, 240)
        file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }
    }

    private suspend fun reload() {
        val list = root.listFiles()?.mapNotNull { d ->
            val f = File(d, "project.json")
            if (!f.exists()) null else runCatching { json.decodeFromString(Project.serializer(), f.readText()) }.getOrNull()
        }.orEmpty()
        // A project made or saved while this was reading wins over the copy just read.
        _projects.update { newer ->
            val fresh = newer.orEmpty()
            val ids = fresh.map { it.id }.toSet()
            (fresh + list.filterNot { it.id in ids || it.id in deleted }).sortedByDescending { it.updatedAt }
        }
    }

    fun get(id: String): Project? = _projects.value?.firstOrNull { it.id == id }

    suspend fun load(id: String): Project? = withContext(Dispatchers.IO) {
        if (id in deleted) null else get(id) ?: runCatching {
            json.decodeFromString(Project.serializer(), File(dir(id), "project.json").readText())
        }.getOrNull()
    }

    suspend fun save(project: Project, touch: Boolean = true): Project = withContext(Dispatchers.IO) {
        val p = if (touch) project.copy(updatedAt = System.currentTimeMillis()) else project
        writeLock.withLock {
            if (p.id in deleted) return@withContext p
            try {
                val d = dir(p.id).apply { mkdirs() }
                val tmp = File(d, "project.json.tmp")
                val bytes = json.encodeToString(Project.serializer(), p).toByteArray()
                // On disk for real before it takes the old file's place, so a flat battery can't leave an empty project.
                tmp.outputStream().use { out -> out.write(bytes); out.flush(); runCatching { out.fd.sync() } }
                if (!tmp.renameTo(File(d, "project.json"))) {
                    File(d, "project.json").writeText(tmp.readText())
                    tmp.delete()
                }
            } catch (e: java.io.IOException) {
                // Usually a full phone. Keep the change in memory so the session goes on, and say so.
                com.reelcap.app.analytics.Analytics.error(e, "save project")
                warnSaveFailed(e)
            }
            _projects.update { list ->
                ((list ?: emptyList()).filterNot { it.id == p.id } + p).sortedByDescending { it.updatedAt }
            }
        }
        p
    }

    private var lastSaveWarning = 0L

    private fun warnSaveFailed(e: Throwable) {
        val now = System.currentTimeMillis()
        if (now - lastSaveWarning < 15_000) return
        lastSaveWarning = now
        val text = if (UserErrors.isNoSpace(e)) "Your phone is full, so Edio couldn't save your latest changes. Free up some space."
        else "Edio couldn't save your latest changes."
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    suspend fun update(id: String, touch: Boolean = true, transform: (Project) -> Project): Project? = updateLock.withLock {
        val current = load(id) ?: return@withLock null
        val next = transform(current)
        if (next == current) current else save(next, touch)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        writeLock.withLock {
            deleted += id
            dir(id).deleteRecursively()
            // The light copy the editor played (render/PreviewCopy) goes with it.
            File(context.cacheDir, "preview").listFiles { f -> f.name.startsWith("${id}_") }?.forEach { it.delete() }
            _projects.update { it?.filterNot { p -> p.id == id } }
        }
        Unit
    }

    /** Re-inserts a project deleted moments ago (undo). Media is gone, so it is only kept in memory until saved. */
    suspend fun restore(project: Project, files: Map<String, ByteArray>) = withContext(Dispatchers.IO) {
        deleted -= project.id
        val d = dir(project.id).apply { mkdirs() }
        try {
            files.forEach { (name, bytes) -> File(d, name).writeBytes(bytes) }
        } catch (e: java.io.IOException) {
            com.reelcap.app.analytics.Analytics.error(e, "restore project")
            warnSaveFailed(e)
        }
        save(project, touch = false)
    }

    suspend fun duplicate(id: String): Project? = withContext(Dispatchers.IO) {
        val src = load(id) ?: return@withContext null
        val newId = UUID.randomUUID().toString()
        try {
            dir(id).copyRecursively(dir(newId), overwrite = true)
        } catch (e: Exception) {
            dir(newId).deleteRecursively()
            com.reelcap.app.analytics.Analytics.error(e, "duplicate project")
            warnSaveFailed(e)
            return@withContext null
        }
        save(src.copy(id = newId, name = "${src.name} copy", createdAt = System.currentTimeMillis(), status = Status.DRAFT, lastExportUri = null))
    }

    suspend fun rename(id: String, name: String) {
        update(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    }

    /** Creates a project for a picked video: copies it into app storage and reads its metadata. */
    suspend fun createFromUri(uri: Uri, settings: Settings): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        var fileName = "Video"
        var size = 0L
        // Keep read access past this app session: the copy runs in the background and may resume
        // after Android restarts the app. (Shared files can't be kept; those are copied right away.)
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { fileName = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        checkCanImport(uri, size)
        val d = dir(id).apply { mkdirs() }
        val now = System.currentTimeMillis()
        // What a new video starts with can be set over the air; otherwise the person's own settings decide.
        val start = com.reelcap.app.update.Live.current.newVideo
        val titles = (start.titles ?: (settings.editStyle == EditStyle.CREATOR)) && com.reelcap.app.update.Live.current.flags.titles
        val template = Templates.byId(start.template) ?: Templates.byId(settings.defaultTemplateId) ?: Templates.all.first()
        val project = Project(
            id = id,
            name = fileName.substringBeforeLast('.').take(40).ifBlank { "New reel" },
            sourceUri = uri.toString(),
            createdAt = now,
            updatedAt = now,
            durationMs = 0,
            stage = Stage.IMPORTING,
            style = template.style,
            language = settings.language,
            script = settings.script,
            cutSilences = start.cutPauses ?: settings.cutSilences,
            autoZoom = start.autoZoom ?: settings.autoZoom,
            autoGraphics = start.popUps ?: true,
            autoScenes = true,
            autoTitles = titles,
            // Titles carry the energy, so nothing else jumps around them.
            effects = if (titles) Effects(emojiPops = false) else Effects(),
            export = ExportSettings(resolution = settings.defaultResolution, fps = settings.defaultFps),
            fileName = fileName,
            sizeBytes = size,
        )
        File(d, "project.json").writeText(json.encodeToString(Project.serializer(), project))
        save(project, touch = false)
    }

    /**
     * Stops before any copying when a video can't work: longer than [maxVideoMs] (captioning that much
     * would run out of memory after a long wait) or bigger than the free space.
     */
    private fun checkCanImport(uri: Uri, size: Long) {
        val durationMs = runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                runCatching { r.release() }
            }
        }.getOrNull()
        if (durationMs != null && durationMs > maxVideoMs) {
            throw UserFacingException(
                "This video is ${durationMs / 60_000} minutes long. Edio is made for short videos: pick one up to " +
                    "${maxVideoMs / 60_000} minutes, or trim it in your gallery first.",
            )
        }
        val need = size + 200L * 1024 * 1024 // the copy, plus room for its sound and thumbnails
        val free = runCatching { root.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (size > 0 && free < need) {
            throw UserFacingException("Your phone needs about ${com.reelcap.app.util.Format.bytes(need)} free to open this video. Free up some space and try again.")
        }
    }

    /** Copies the picked video into the project folder and fills in metadata + thumbnail. */
    suspend fun importMedia(id: String, onProgress: (Float) -> Unit): Project = withContext(Dispatchers.IO) {
        val p = load(id) ?: throw UserFacingException("This project was deleted.")
        val target = sourceFile(id)
        if (!target.exists() || target.length() == 0L) {
            val tmp = File(dir(id), "source.tmp")
            context.contentResolver.openInputStream(Uri.parse(p.sourceUri))?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var copied = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        copied += r
                        if (p.sizeBytes > 0) onProgress((copied.toFloat() / p.sizeBytes).coerceIn(0f, 1f))
                    }
                }
            } ?: throw UserFacingException("Edio couldn't open this video. Pick it again from your gallery.")
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            // The copy is ours now; give back the long-lived access taken when it was picked.
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(p.sourceUri), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        var facts = factsOf(target)
        if (facts.durationMs <= 0) { tidy(target); facts = factsOf(target) }
        if (facts.durationMs <= 0 || facts.width <= 0 || facts.height <= 0) throw UserFacingException(UserErrors.NOT_A_VIDEO)
        // Only a picture: without one the import goes on.
        if (!thumbFile(id).exists()) runCatching {
            PhoneMedia.ask(10_000) { makeThumb(target, thumbFile(id), facts.durationMs) } ?: android.util.Log.w("EdioVideo", "No picture: the phone didn't answer")
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        // Onto the latest version: the language or template may have been changed while the video was copying.
        update(id) { it.copy(durationMs = facts.durationMs, width = facts.width, height = facts.height, rotation = facts.rotation, sizeBytes = target.length()).withDerived() }
            ?: throw UserFacingException("This project was deleted.")
    }

    private data class Facts(val durationMs: Long, val width: Int, val height: Int, val rotation: Int)

    /** All zero for a file that isn't a video. */
    private suspend fun factsOf(video: File): Facts = PhoneMedia.ask(20_000) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(video.absolutePath)
            fun number(key: Int) = r.extractMetadata(key)?.toLongOrNull() ?: 0L
            Facts(
                number(MediaMetadataRetriever.METADATA_KEY_DURATION), number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(),
                number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(), number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt(),
            )
        } catch (_: RuntimeException) {
            Facts(0, 0, 0, 0)
        } finally {
            runCatching { r.release() }
        }
    } ?: throw UserFacingException(PhoneMedia.STUCK)

    private fun makeThumb(video: File, into: File, durationMs: Long) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(video.absolutePath)
            val bmp = frameAt(r, minOf(1_000_000L, durationMs * 500), 480) ?: return
            into.outputStream().use { scaleDown(bmp, 480).compress(Bitmap.CompressFormat.JPEG, 82, it) }
        } finally {
            runCatching { r.release() }
        }
    }

    /** A video that doesn't say how long it is was saved in pieces: put together in one, it does. */
    private suspend fun tidy(video: File) {
        val plain = File(video.parentFile, "source.plain.mp4").apply { delete() }
        try {
            com.reelcap.app.render.PlainCopy.write(video, plain)
            if (factsOf(plain).durationMs > 0 && com.reelcap.app.render.swapFile(plain, video)) com.reelcap.app.analytics.Analytics.event("video_repaired", "in pieces")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not a video after all, or one nothing here reads: what comes next says so.
            if (UserErrors.isNoSpace(e)) throw e
            android.util.Log.w("EdioVideo", "Couldn't put this video together", e)
        } finally {
            plain.delete()
        }
    }

    /** A frame already scaled down by the decoder, so a 4K video doesn't need a 33 MB bitmap. */
    private fun frameAt(r: MediaMetadataRetriever, timeUs: Long, maxSide: Int): Bitmap? {
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSide, maxSide)?.let { return it }
        }
        return r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    private fun scaleDown(bmp: Bitmap, maxSide: Int): Bitmap {
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale >= 1f) return bmp
        return Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
    }

    companion object {
        /** How the files of [backdropFile] start. */
        const val BACKDROP = "backdrop_"
        /** Longest video Edio takes. Reels are short; captioning an hour of audio would run out of memory. */
        /** The longest video Edio takes (15 minutes unless changed over the air). */
        val maxVideoMs: Long get() = com.reelcap.app.update.Live.current.limits.maxVideoMs
    }
}
