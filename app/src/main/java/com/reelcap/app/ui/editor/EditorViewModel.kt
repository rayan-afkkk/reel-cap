package com.reelcap.app.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.reelcap.app.audio.AudioAnalysis
import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.data.AudioSettings
import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.Word
import com.reelcap.app.data.Zoom
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

data class EditorState(
    val project: Project? = null,
    val timeline: CaptionTimeline = CaptionTimeline(emptyList(), emptyList(), 0),
    val timeMap: TimeMap = TimeMap(emptyList()),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedGroupId: String? = null,
    val saving: Boolean = false,
)

@HiltViewModel
class EditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedState: SavedStateHandle,
    private val repo: ProjectRepository,
    private val settings: SettingsRepository,
    val renderer: CaptionRenderer,
    @com.reelcap.app.di.AppScope private val appScope: kotlinx.coroutines.CoroutineScope,
) : ViewModel() {
    val id: String = checkNotNull(savedState["id"])

    val silenceThreshold: Float get() = settings.settings.value.silenceThresholdDb

    private val _state = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _waveform = MutableStateFlow(FloatArray(0))
    val waveform: StateFlow<FloatArray> = _waveform.asStateFlow()

    /** Filmstrip frames sampled across SOURCE time: (sourceMs, frame). */
    private val _filmstrip = MutableStateFlow<List<Pair<Long, ImageBitmap>>>(emptyList())
    val filmstrip: StateFlow<List<Pair<Long, ImageBitmap>>> = _filmstrip.asStateFlow()

    private val undo = ArrayDeque<Project>()
    private val redo = ArrayDeque<Project>()
    private var saveJob: Job? = null
    private var playlistKey: List<Segment>? = null

    val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { _playing.value = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) { pause(); seekTo(0, 0) }
            }
        })
    }

    init {
        viewModelScope.launch {
            val p = repo.load(id) ?: return@launch
            apply(p.withDerived(), pushHistory = false, save = false)
            launch(Dispatchers.IO) { AudioAnalysis.readFloats(repo.waveformFile(id))?.let { _waveform.value = it } }
            launch(Dispatchers.IO) { loadFilmstrip(p) }
        }
    }

    // ------------------------------------------------------------ playback

    fun editedPosition(): Long {
        val s = _state.value
        if (player.mediaItemCount == 0) return 0
        return (s.timeMap.offsetOf(player.currentMediaItemIndex) + player.currentPosition).coerceIn(0, s.timeMap.editedDurationMs)
    }

    fun seekEdited(ms: Long) {
        if (player.mediaItemCount == 0) return
        val (idx, off) = _state.value.timeMap.locate(ms.coerceAtLeast(0))
        player.seekTo(idx.coerceIn(0, player.mediaItemCount - 1), off)
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) seekEdited(0)
            player.play()
        }
    }

    fun pause() = player.pause()

    private fun updatePlaylist(p: Project, keepPositionEdited: Long?) {
        if (playlistKey == p.keepSegments) return
        playlistKey = p.keepSegments
        val uri = Uri.fromFile(repo.sourceFile(p.id))
        val items = p.keepSegments.map { s ->
            MediaItem.Builder()
                .setUri(uri)
                .setMediaId("${s.startMs}-${s.endMs}")
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.startMs).setEndPositionMs(s.endMs).build()
                )
                .build()
        }
        val map = TimeMap(p.keepSegments)
        val (idx, off) = map.locate(keepPositionEdited ?: 0)
        player.setMediaItems(items, idx.coerceIn(0, (items.size - 1).coerceAtLeast(0)), off)
        player.prepare()
    }

    private fun applyAudio(a: AudioSettings) {
        player.volume = if (a.keepOriginal) a.volume.coerceIn(0f, 1f) else 0f
    }

    // ------------------------------------------------------------ editing core

    private fun apply(p: Project, pushHistory: Boolean = true, save: Boolean = true) {
        val old = _state.value.project
        if (pushHistory && old != null) {
            undo.addLast(old)
            if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        val position = if (old != null) _state.value.timeMap.toSource(editedPosition()) else null
        val map = TimeMap(p.keepSegments)
        val timeline = CaptionTimeline.build(p.groups, p.zooms, map, p.style.uppercase, romanize = false)
        _state.value = _state.value.copy(
            project = p, timeline = timeline, timeMap = map,
            canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
        )
        updatePlaylist(p, position?.let { map.toEdited(it) })
        applyAudio(p.audio)
        if (save) scheduleSave(p)
    }

    private fun scheduleSave(p: Project) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            _state.value = _state.value.copy(saving = true)
            repo.save(p)
            _state.value = _state.value.copy(saving = false)
        }
    }

    /** Writes any pending autosave immediately (e.g. on back). */
    fun flush() {
        val p = _state.value.project ?: return
        if (saveJob?.isActive == true) {
            saveJob?.cancel()
            viewModelScope.launch { repo.save(p) }
        }
    }

    private inline fun edit(transform: (Project) -> Project) {
        val p = _state.value.project ?: return
        val next = transform(p)
        if (next != p) apply(next)
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        _state.value.project?.let { redo.addLast(it) }
        apply(prev, pushHistory = false)
    }

    fun redo() {
        val next = redo.removeLastOrNull() ?: return
        _state.value.project?.let { undo.addLast(it) }
        apply(next, pushHistory = false)
    }

    fun select(groupId: String?) { _state.value = _state.value.copy(selectedGroupId = groupId) }

    // ------------------------------------------------------------ captions

    fun rename(name: String) = edit { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun setGroupText(groupId: String, text: String) = edit { p ->
        p.copy(groups = p.groups.mapNotNull { g -> if (g.id == groupId) CaptionGrouper.retext(g, text).takeIf { it.words.isNotEmpty() } else g })
    }

    fun deleteGroup(groupId: String) {
        edit { p -> p.copy(groups = p.groups.filterNot { it.id == groupId }) }
        if (_state.value.selectedGroupId == groupId) select(null)
    }

    fun splitGroup(groupId: String) = edit { p ->
        p.copy(groups = p.groups.flatMap { g -> if (g.id == groupId) CaptionGrouper.split(g, (g.words.size + 1) / 2) else listOf(g) })
    }

    fun mergeWithNext(groupId: String) = edit { p ->
        val i = p.groups.indexOfFirst { it.id == groupId }
        if (i < 0 || i >= p.groups.lastIndex) p
        else p.copy(groups = p.groups.toMutableList().apply { this[i] = CaptionGrouper.merge(this[i], this[i + 1]); removeAt(i + 1) })
    }

    /** Retimes a group from EDITED-time edges chosen on the timeline. */
    fun retimeGroup(groupId: String, editedStart: Long, editedEnd: Long) = edit { p ->
        val map = _state.value.timeMap
        val s = map.toSource(editedStart)
        val e = map.toSource(editedEnd).coerceAtLeast(s + 120)
        val i = p.groups.indexOfFirst { it.id == groupId }
        if (i < 0) return@edit p
        val prevEnd = p.groups.getOrNull(i - 1)?.endMs ?: 0
        val nextStart = p.groups.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE
        val start = s.coerceIn(prevEnd, nextStart - 120)
        val end = e.coerceIn(start + 120, nextStart)
        p.copy(groups = p.groups.toMutableList().apply { this[i] = CaptionGrouper.retime(this[i], start, end) })
    }

    fun addCaptionAtPlayhead() = edit { p ->
        val src = _state.value.timeMap.toSource(editedPosition())
        val nextStart = p.groups.firstOrNull { it.startMs > src }?.startMs ?: (src + 1500)
        val end = minOf(src + 1500, nextStart).coerceAtLeast(src + 300)
        val g = CaptionGroup(UUID.randomUUID().toString(), listOf(Word("New", src, (src + end) / 2), Word("caption", (src + end) / 2, end)))
        _state.value = _state.value.copy(selectedGroupId = g.id)
        p.copy(groups = (p.groups + g).sortedBy { it.startMs })
    }

    fun setStyle(style: CaptionStyle) = edit { p ->
        val regroup = style.wordsPerLine != p.style.wordsPerLine
        val groups = if (regroup) EmphasisDetector.markKeys(CaptionGrouper.group(p.groups.flatMap { it.words }, style.wordsPerLine)) else p.groups
        p.copy(style = style, groups = groups)
    }

    // ------------------------------------------------------------ trim / silences / zoom / audio / effects

    fun setTrim(startMs: Long, endMs: Long) = edit { p ->
        val t = Segment(startMs.coerceIn(0, p.durationMs - 500), endMs.coerceIn(startMs + 500, p.durationMs))
        p.copy(trim = if (t.startMs <= 0 && t.endMs >= p.durationMs) null else t).withDerived()
    }

    fun setCutSilences(on: Boolean) = edit { it.copy(cutSilences = on).withDerived() }

    fun redetectSilences(thresholdDb: Float) = viewModelScope.launch {
        val pcm = withContext(Dispatchers.IO) { AudioAnalysis.readFloats(repo.pcmFile(id)) } ?: return@launch
        val p = _state.value.project ?: return@launch
        val silences = withContext(Dispatchers.Default) { AudioAnalysis.detectSilences(pcm, thresholdDb, p.groups.flatMap { it.words }) }
        edit { it.copy(silences = silences).withDerived() }
        settings.setSilenceThreshold(thresholdDb)
    }

    fun addZoomAtPlayhead() = edit { p ->
        val src = _state.value.timeMap.toSource(editedPosition())
        p.copy(zooms = (p.zooms + Zoom(UUID.randomUUID().toString(), src, auto = false)).sortedBy { it.atMs })
    }

    fun removeZoom(zoomId: String) = edit { p -> p.copy(zooms = p.zooms.filterNot { it.id == zoomId }) }

    fun setZoomScale(zoomId: String, scale: Float) = edit { p -> p.copy(zooms = p.zooms.map { if (it.id == zoomId) it.copy(scale = scale) else it }) }

    fun setAutoZoom(on: Boolean) = edit { p ->
        val manual = p.zooms.filterNot { it.auto }
        p.copy(autoZoom = on, zooms = if (on) (manual + EmphasisDetector.autoZooms(p.groups)).sortedBy { it.atMs } else manual)
    }

    fun setAudio(audio: AudioSettings) = edit { it.copy(audio = audio) }
    fun setEffects(effects: Effects) = edit { it.copy(effects = effects) }

    // ------------------------------------------------------------ filmstrip

    private fun loadFilmstrip(p: Project) {
        val file = repo.sourceFile(p.id)
        if (!file.exists() || p.durationMs <= 0) return
        val count = (p.durationMs / 1500).toInt().coerceIn(6, 48)
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            val frames = mutableListOf<Pair<Long, ImageBitmap>>()
            for (i in 0 until count) {
                val t = p.durationMs * i / count
                val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= 27) {
                    r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 170)
                } else r.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                    Bitmap.createScaledBitmap(it, 96, (96f * it.height / it.width).toInt().coerceAtLeast(1), true)
                }
                if (bmp != null) {
                    frames += t to bmp.asImageBitmap()
                    if (i % 6 == 5) _filmstrip.value = frames.toList()
                }
            }
            _filmstrip.value = frames
        } catch (_: Exception) {
        } finally {
            r.release()
        }
    }

    override fun onCleared() {
        _state.value.project?.let { p -> if (saveJob?.isActive == true) appScope.launch { repo.save(p) } }
        player.release()
        super.onCleared()
    }
}
