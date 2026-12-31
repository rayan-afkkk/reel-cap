package com.reelcap.app.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import com.reelcap.app.data.CaptionPlace
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.BRoll
import com.reelcap.app.data.BRollKind
import com.reelcap.app.data.RenderBRoll
import com.reelcap.app.data.activeAt
import com.reelcap.app.data.buildBRolls
import com.reelcap.app.data.Word
import com.reelcap.app.data.Zoom
import com.reelcap.app.data.withCaptionStyle
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.caption.GraphicDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/** Caption placement edits either every caption at once or just one. */
enum class PlaceScope { ALL, ONE }

/** Snap guides shown on the preview while a caption is dragged (fractions of the frame). */
/**
 * What to draw while something is moved on the preview: snap lines ([centerX]/[lineY] for captions,
 * [xs]/[ys] as frame fractions for anything), the app-covered areas, and a small readout such as "90°".
 */
data class PlaceGuides(
    val centerX: Boolean,
    val lineY: Float?,
    val showSafe: Boolean,
    val xs: List<Float> = emptyList(),
    val ys: List<Float> = emptyList(),
    val label: String? = null,
)

/** What the app adds over the video by itself. */
enum class AutoAdds(val label: String) { TITLES("Titles"), POPUPS("Pop-ups"), NONE("Nothing") }

val Project.autoAdds: AutoAdds get() = when { titlesOn -> AutoAdds.TITLES; autoGraphics -> AutoAdds.POPUPS; else -> AutoAdds.NONE }

/** The parts of the automatic edit the brief lists, each removable in one tap. */
enum class BriefItem { PAUSES, FILLERS, VIRAL, FOLLOW, TITLES, POPUPS, SCENES, TEXT, ZOOMS, EMOJI, BROLL, COLOR, HOOK }

data class EditorState(
    val project: Project? = null,
    val timeline: CaptionTimeline = CaptionTimeline(emptyList(), emptyList(), 0),
    val timeMap: TimeMap = TimeMap(emptyList()),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedGroupId: String? = null,
    val saving: Boolean = false,
    val brolls: List<RenderBRoll> = emptyList(),
    val selectedBRollId: String? = null,
    val importingBRoll: Boolean = false,
    val selectedGraphicId: String? = null,
    /** The video clip picked on the timeline (SOURCE range between the user's splits). */
    val selectedClip: Segment? = null,
    /** The opening ("intro") or ending ("outro") screen picked on the timeline. */
    val selectedCard: String? = null,
    /** The cut picked for a transition: the SOURCE start of the clip that comes in. */
    val selectedCut: Long? = null,
) {
    val selectedGraphic: Graphic? get() = selectedGraphicId?.let { id -> project?.graphics?.firstOrNull { it.id == id } }
    /** Anything picked, on the video or the timeline. */
    val anySelected: Boolean get() = selectedGroupId != null || selectedBRollId != null || selectedGraphicId != null || selectedClip != null || selectedCard != null
}

/** How far (fraction of frame height) a caption keeps from the face centre. */
private const val FACE_CLEAR = 0.2f

@HiltViewModel
class EditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedState: SavedStateHandle,
    private val repo: ProjectRepository,
    private val settings: SettingsRepository,
    val renderer: CaptionRenderer,
    /** For the small moving scenes in the Scenes sheet, which draw with their own renderer. */
    val fonts: com.reelcap.app.caption.CaptionFonts,
    @com.reelcap.app.di.AppScope private val appScope: kotlinx.coroutines.CoroutineScope,
    private val chatStore: com.reelcap.app.smart.ChatStore,
    private val chatRunner: com.reelcap.app.smart.ChatRunner,
    private val aiQuota: com.reelcap.app.smart.AiQuota,
    private val entitlements: com.reelcap.app.data.EntitlementRepository,
    private val clipAppender: com.reelcap.app.render.ClipAppender,
    private val pauses: com.reelcap.app.audio.PauseFinder,
    private val frameSaver: com.reelcap.app.render.FrameSaver,
    private val previewCopy: com.reelcap.app.render.PreviewCopy,
    private val backdrops: com.reelcap.app.render.Backdrops,
    private val repair: com.reelcap.app.render.VideoRepair,
) : ViewModel() {
    val id: String = checkNotNull(savedState["id"])

    val silenceThreshold: Float get() = settings.settings.value.silenceThresholdDb

    /** First-frame thumbnail, used for the blurred editor backdrop. */
    fun thumb(): java.io.File = repo.thumbFile(id)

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
    /** What the player has now: the file, and the parts of it. */
    private var playlistKey: Pair<java.io.File, List<Segment>>? = null
    /** The light copy of the video was finished while it played: it changes over at the next pause. */
    private var copyWaiting = false
    private var copyErrors = 0
    /** Since when the player has been waiting for the video, while it should be playing. */
    private var waitingSince = 0L

    private var playerRetries = 0
    /** The phone's video chip took the video and then stopped in it: the decoders in software take over. */
    private var softDecoder = false
    private var decoderErrors = 0
    private var repairJob: Job? = null
    private var repairTried = false
    /** Why the repair didn't help: "try again" would be the wrong thing to say after that. */
    private var cantPlay: String? = null
    /** The preview has a new surface. While paused it gets one single frame, and a phone can lose that one: it stayed
     *  black until something moved. So the first frame on a new surface is asked for a second time. */
    private var newSurface = true

    private fun drawAgain() {
        if (player.playWhenReady || player.playbackState != Player.STATE_READY) return
        // A seek to the very same spot does nothing.
        player.seekTo(player.currentPosition + 1)
    }

    val player: ExoPlayer = com.reelcap.app.render.localPlayer(context, 32) { softDecoder }
        // Other apps' sound stops while the preview plays, and the preview stops for a call or when headphones come out.
        .setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
        addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                playerRetries = 0
                if (!newSurface) return
                newSurface = false
                viewModelScope.launch { delay(300); drawAgain() }
            }
            override fun onSurfaceSizeChanged(width: Int, height: Int) { if (width == 0 || height == 0) newSurface = true }
            // Phones take the video decoder back when another app needs it (the camera, a call): start it again where it was.
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.w("EdioPlayer", "Preview stopped: ${error.errorCodeName}", error)
                // The light copy is gone (the cache was cleared) or won't play here: the video itself takes over.
                val file = playlistKey?.first
                if (file != null && previewCopy.isCopy(file) && (++copyErrors > 1 || !file.exists())) {
                    copyErrors = 0
                    previewCopy.refuse(file)
                    _state.value.project?.let { updatePlaylist(it, editedPosition()); syncClip() }
                    return
                }
                // Not when another app took the video chip (4006): that passes by itself.
                if (error.errorCode in 4000..4005 && ++decoderErrors >= 2 && !softDecoder) {
                    softDecoder = true
                    playerRetries = 0
                    viewModelScope.launch { delay(100); wakePlayer() }
                    return
                }
                if (playerRetries >= 3) {
                    this@EditorViewModel.pause()
                    com.reelcap.app.analytics.Analytics.event("preview_stopped", error.errorCodeName)
                    repairVideo(error.errorCode)
                    return
                }
                playerRetries++
                viewModelScope.launch { delay(300L * playerRetries); wakePlayer() }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (cardJob?.isActive != true) _playing.value = isPlaying
                android.util.Log.i("EdioPlayer", "${if (isPlaying) "plays" else "stands"} at ${editedPosition()} ms")
            }
            override fun onPlaybackStateChanged(state: Int) {
                noteWaiting(state)
                if (state != Player.STATE_ENDED) return
                // With an end card, play on into it; otherwise go back to the start.
                val map = _state.value.timeMap
                if (map.tailMs > 0 && playWhenReady) { cardAt = map.videoEndMs; runCard() }
                else { this@EditorViewModel.pause(); seekEdited(0) }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncClip()
            // Sound but no picture: nothing on this phone reads it, and the player doesn't call that an error.
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                val video = androidx.media3.common.C.TRACK_TYPE_VIDEO
                if (tracks.containsType(video) && !tracks.isTypeSelected(video)) repairVideo(0)
            }
        })
    }

    init {
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                android.util.Log.i("EdioPlayer", "dropped $droppedFrames frames in $elapsedMs ms")
            }
            // Among others: the sound is off by more than 0.2 s from where it should be.
            override fun onAudioSinkError(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioSinkError: Exception) {
                android.util.Log.w("EdioPlayer", "sound: ${audioSinkError.message}")
            }
        })
    }

    /** Second, always-muted player that shows B-roll video clips in the preview. */
    val brollPlayer: ExoPlayer = com.reelcap.app.render.localPlayer(context, 16).build().apply {
        volume = 0f
        repeatMode = Player.REPEAT_MODE_OFF
    }
    private var brollLoaded: String? = null

    /** Keeps count of the moments the preview stood still, so a phone that struggles shows up in the numbers. */
    private fun noteWaiting(state: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (state == Player.STATE_BUFFERING && player.playWhenReady) { waitingSince = now; return }
        if (state != Player.STATE_READY || waitingSince == 0L) return
        val ms = now - waitingSince
        waitingSince = 0L
        android.util.Log.i("EdioPlayer", "waited $ms ms at part ${player.currentMediaItemIndex}, copy ${previewCopy.isCopy(playlistKey?.first)}")
        if (ms >= 500) com.reelcap.app.analytics.Analytics.timing("Preview waits", ms)
    }

    private val _brollThumbs = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val brollThumbs: StateFlow<Map<String, ImageBitmap>> = _brollThumbs.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    /** The project no longer exists (deleted, or opened from an old notification): the screen closes. */
    private val _gone = MutableStateFlow(false)
    val gone: StateFlow<Boolean> = _gone.asStateFlow()

    /** An added clip had music, which Edio took out: the editor shows a pop-up saying so. */
    private val _musicRemovedNotice = MutableStateFlow(false)
    val musicRemovedNotice: StateFlow<Boolean> = _musicRemovedNotice.asStateFlow()
    fun dismissMusicRemovedNotice() { _musicRemovedNotice.value = false }

    // ------------------------------------------------------------ B-roll suggestions
    private val _brollIdeas = MutableStateFlow<List<com.reelcap.app.caption.BRollIdea>>(emptyList())
    val brollIdeas: StateFlow<List<com.reelcap.app.caption.BRollIdea>> = _brollIdeas.asStateFlow()
    private val _brollIdeasOpen = MutableStateFlow(false)
    val brollIdeasOpen: StateFlow<Boolean> = _brollIdeasOpen.asStateFlow()
    /** idea id -> B-roll id placed for it. */
    private val _filledIdeas = MutableStateFlow<Map<String, String>>(emptyMap())
    val filledIdeas: StateFlow<Map<String, String>> = _filledIdeas.asStateFlow()
    private val _fillingIdea = MutableStateFlow<String?>(null)
    val fillingIdea: StateFlow<String?> = _fillingIdea.asStateFlow()

    /** Opens the suggestions sheet (recomputing the moments for the current edit). */
    fun openBRollIdeas() {
        val p = _state.value.project ?: return
        val ideas = com.reelcap.app.caption.BRollSuggester.suggest(p.groups, _state.value.timeMap)
        if (ideas.isEmpty()) { _message.value = "No clear B-roll moments found. Use Auto place instead."; return }
        _brollIdeas.value = ideas
        _filledIdeas.value = _filledIdeas.value.filterValues { bid -> p.broll.any { it.id == bid } }
        _brollIdeasOpen.value = true
        pause()
    }

    fun closeBRollIdeas() {
        _brollIdeasOpen.value = false
        val p = _state.value.project ?: return
        if (!p.brollPrompted) apply(p.copy(brollPrompted = true), pushHistory = false)
    }

    /** Imports a photo or clip and drops it exactly on the suggested moment (replacing an earlier pick for it). */
    fun fillBRollIdea(idea: com.reelcap.app.caption.BRollIdea, uri: android.net.Uri) {
        if (_fillingIdea.value != null) return
        _fillingIdea.value = idea.id
        viewModelScope.launch {
            try {
                val b = repo.importBRoll(id, uri)
                val s = _state.value
                val p = s.project ?: return@launch
                val previous = _filledIdeas.value[idea.id]
                val others = s.brolls.filter { it.id != previous }
                val start = idea.editedMs
                val want = when (b.kind) { com.reelcap.app.data.BRollKind.IMAGE -> 2500L; com.reelcap.app.data.BRollKind.VIDEO -> 3000L }.coerceAtMost(b.maxDurationMs)
                val nextBusy = others.filter { it.startMs >= start }.minOfOrNull { it.startMs } ?: s.timeMap.editedDurationMs
                if (others.any { start >= it.startMs && start < it.endMs }) { _message.value = "There's already B-roll at that moment."; return@launch }
                val dur = want.coerceAtMost(nextBusy - start - 200)
                if (dur < 700) { _message.value = "Not enough room at that moment."; return@launch }
                val placed = b.copy(atMs = idea.atMs, durationMs = dur)
                apply(p.copy(broll = p.broll.filterNot { it.id == previous } + placed))
                _filledIdeas.value = _filledIdeas.value + (idea.id to placed.id)
            } catch (e: Exception) {
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add that file.")
            } finally {
                _fillingIdea.value = null
            }
        }
    }

    init {
        startSoundCues()
        // Posted, never run on the spot: when the project was read in no time, this went on while the editor was still
        // being made, and used things further down this class that didn't exist yet.
        viewModelScope.launch(Dispatchers.Main) {
            // Before loading, so a chat answer finishing in the background waits for this editor to apply it.
            chatStore.attach(id)
            var p = repo.load(id) ?: run { _gone.value = true; return@launch }
            val working = setOf(com.reelcap.app.data.Stage.IMPORTING, com.reelcap.app.data.Stage.PROCESSING)
            if (p.stage in working) {
                // Still being captioned: saving an edit now would put this copy, without captions, over the finished one.
                repo.projects.first { all -> all != null && all.firstOrNull { it.id == id }?.stage !in working }
                p = repo.load(id) ?: run { _gone.value = true; return@launch }
            }
            val needsGraphics = p.autoGraphics && (!p.graphicsDetected || !p.topicsDetected)
            if (needsGraphics) {
                // Projects made before motion graphics (or topic pop-ups) existed: detect once on open.
                val words = p.groups.flatMap { it.words }
                val base = if (p.graphicsDetected) p.graphics else (p.graphics + GraphicDetector.detect(words)).sortedBy { it.atMs }
                p = p.copy(graphics = com.reelcap.app.data.PopupDesigns.dress((base + com.reelcap.app.caption.TopicDetector.detect(words, base)).sortedBy { it.atMs }, p.id), graphicsDetected = true, topicsDetected = true)
            }
            apply(p.withDerived(), pushHistory = false, save = needsGraphics)
            launch { previewCopy.made.collect { useCopy() } }
            launch { backdrops.made.drop(1).collect { useBackdrop() } }
            previewCopy.start(p)
            // Chat answers that finished while the editor was closed (or arrive while it's open) land here.
            launch { chatStore.requests(id).collect { list -> list.filter { it.state == com.reelcap.app.smart.ChatState.DONE && !it.applied }.forEach { applyChat(it) } } }
            chatRunner.kick(id) // anything left waiting when the app last closed
            launch(Dispatchers.IO) { AudioAnalysis.readFloats(repo.waveformFile(id))?.let { _waveform.value = it } }
            launch(Dispatchers.IO) { loadFilmstrip(p) }
        }
    }

    // ------------------------------------------------------------ playback

    /** Edited time while a title card is on screen (the video player sits still under it). */
    private var cardAt: Long? = null
    private var cardJob: Job? = null

    fun editedPosition(): Long {
        cardAt?.let { return it }
        val s = _state.value
        if (player.mediaItemCount == 0) return 0
        val i = player.currentMediaItemIndex
        // A part can last a few ms longer than planned (see CutPoints): never count on into the next one.
        val inside = (player.currentPosition / s.timeMap.speedOf(i)).toLong().coerceAtMost(s.timeMap.segments.getOrNull(i)?.editedMs ?: Long.MAX_VALUE)
        return (s.timeMap.offsetOf(i) + inside).coerceIn(0, s.timeMap.editedDurationMs)
    }

    /** Each clip plays at the speed and as loud as the user made it. */
    private fun syncClip() {
        val s = _state.value
        val speed = s.timeMap.speedOf(player.currentMediaItemIndex)
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
        val clip = s.project?.keepSegments?.getOrNull(player.currentMediaItemIndex)
        val p = s.project ?: return
        setLoudness(p.volumeAt(clip?.let { (it.startMs + it.endMs) / 2 } ?: 0L))
    }

    private var booster: android.media.audiofx.LoudnessEnhancer? = null

    /** A player only goes up to its own full volume; anything above that is boosted, so the preview sounds like the export. */
    private fun setLoudness(volume: Float) {
        player.volume = volume.coerceIn(0f, 1f)
        if (volume <= 1f && booster == null) return
        runCatching {
            val b = booster ?: android.media.audiofx.LoudnessEnhancer(player.audioSessionId).also { booster = it }
            b.setTargetGain(if (volume > 1f) (2000 * kotlin.math.log10(volume)).toInt() else 0)
            b.enabled = volume > 1f
        }
    }

    fun seekEdited(ms: Long) {
        if (player.mediaItemCount == 0) return
        val map = _state.value.timeMap
        val t = ms.coerceIn(0, map.editedDurationMs)
        val (idx, off) = map.locate(t)
        player.seekTo(idx.coerceIn(0, player.mediaItemCount - 1), off)
        if (map.onCard(t)) {
            cardAt = t
            // Playing into a card: the card clock takes over from the player.
            if (player.isPlaying) { player.pause(); runCard() }
        } else {
            val wasCard = cardJob?.isActive == true
            cardAt = null
            if (wasCard) { cardJob?.cancel(); player.play() }
        }
    }

    /** Something is moving on the preview, so the screen needs every frame. */
    val moving: Boolean get() = _playing.value || player.isPlaying || cardJob?.isActive == true

    fun togglePlay() { if (_playing.value) pause() else play() }

    /** Plays from [ms] on the edited timeline, wherever the playhead is and whether or not it was playing. */
    fun playFrom(ms: Long) {
        pause()
        seekEdited(ms.coerceAtLeast(0))
        play()
    }

    /** A finger on the time bar: the video stands still and follows it. */
    fun scrub(ms: Long) {
        if (_playing.value) pause()
        seekEdited(ms)
    }

    /** The video itself won't play: it is written again in a form that does (render/VideoRepair), once. Pressing play tries as before. */
    private fun repairVideo(code: Int) {
        if (repairJob?.isActive == true) return
        val stopped = "The preview stopped. Press play to try again." + if (code > 0) " (Code $code)" else ""
        if (repairTried) { _message.value = cantPlay ?: stopped; return }
        repairTried = true
        repairJob = viewModelScope.launch {
            try {
                if (!repair.fix(id, onStart = { _message.value = "This video needs a quick fix to play. One moment." })) { _message.value = stopped; return@launch }
                val fixed = repo.load(id) ?: return@launch
                val p = _state.value.project ?: return@launch
                val at = editedPosition()
                playlistKey = null
                softDecoder = false
                playerRetries = 0
                apply(p.copy(width = fixed.width, height = fixed.height, rotation = fixed.rotation, sizeBytes = fixed.sizeBytes), pushHistory = false)
                seekEdited(at)
                showVideoOf(p)
                _message.value = "Fixed. Press play."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.reelcap.app.analytics.Analytics.error(e, "repair video")
                if (e is com.reelcap.app.data.UserFacingException) cantPlay = e.message
                _message.value = com.reelcap.app.data.UserErrors.message(e, stopped)
            }
        }
    }

    /** The editor isn't on screen. A phone can run only a few video decoders at once, and an export (or another app) needs
     *  them more than a paused preview does. */
    private var asleep = false

    fun sleep() {
        if (asleep) return
        pause()
        asleep = true
        newSurface = true
        player.stop()
        brollPlayer.stop()
        brollLoaded = null
    }

    fun wake() {
        asleep = false
        wakePlayer()
    }

    /** Gets the preview going again if it stopped on an error. */
    private fun wakePlayer() {
        if (asleep) return
        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) player.prepare()
    }

    fun play() {
        playerRetries = 0
        wakePlayer()
        val map = _state.value.timeMap
        if (editedPosition() >= map.editedDurationMs - 40) seekEdited(0)
        if (cardAt != null) runCard() else player.play()
    }

    fun pause() {
        cardJob?.cancel()
        cardJob = null
        player.pause()
        _playing.value = false
        if (copyWaiting) useCopy()
    }

    /** Changes over to the light copy of the video when there is one, at the same spot. */
    private fun useCopy() {
        val p = _state.value.project ?: return
        copyWaiting = moving
        if (copyWaiting) return
        updatePlaylist(p, editedPosition())
        syncClip()
    }

    /**
     * Plays a title card: a clock moves through the card's time while the video waits. At the end of
     * the opening card the video starts; at the end of the end card playback stops at the start.
     */
    private fun runCard() {
        cardJob?.cancel()
        _playing.value = true
        cardJob = viewModelScope.launch {
            var last = android.os.SystemClock.uptimeMillis()
            while (true) {
                delay(16)
                val now = android.os.SystemClock.uptimeMillis()
                val t = (cardAt ?: return@launch) + (now - last)
                last = now
                val map = _state.value.timeMap
                when {
                    t < map.leadMs || (map.tailMs > 0 && t >= map.videoEndMs && t < map.editedDurationMs) -> cardAt = t
                    t >= map.editedDurationMs -> {
                        cardAt = null
                        cardJob = null
                        player.pause()
                        _playing.value = false
                        seekEdited(0)
                        return@launch
                    }
                    else -> {
                        // The opening card is over: the video takes it from here.
                        cardAt = null
                        cardJob = null
                        player.seekTo(0, 0)
                        player.play()
                        return@launch
                    }
                }
            }
        }
    }

    private fun updatePlaylist(p: Project, keepPositionEdited: Long?) {
        val key = previewCopy.best(p) to p.keepSegments
        if (playlistKey == key) return
        playlistKey = key
        val uri = Uri.fromFile(key.first)
        val cuts = previewCopy.cuts(key.first, p.keepSegments)
        val items = p.keepSegments.mapIndexed { i, s ->
            MediaItem.Builder()
                .setUri(uri)
                .setMediaId("${s.startMs}-${s.endMs}")
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionUs(cuts[i].startUs).setEndPositionUs(cuts[i].endUs)
                        .setStartsAtKeyFrame(cuts[i].joins) // "don't stop before this one": the few frames too many are dropped
                        .build()
                )
                .build()
        }
        val map = p.timeMap()
        val (idx, off) = map.locate(keepPositionEdited ?: 0)
        player.setMediaItems(items, idx.coerceIn(0, (items.size - 1).coerceAtLeast(0)), off)
        if (!asleep) player.prepare()
    }

    // ------------------------------------------------------------ editing core

    private fun apply(p: Project, pushHistory: Boolean = true, save: Boolean = true) {
        val old = _state.value.project
        // A drag that was cut short (a call, the app switcher) is one step back together with this edit.
        val before = liveBase ?: old
        if (pushHistory && before != null) {
            liveBase = null
            undo.addLast(before)
            if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        val position = if (old != null) _state.value.timeMap.toSource(editedPosition()) else null
        val map = p.timeMap()
        val timeline = CaptionTimeline.of(p, map)
        val brolls = buildBRolls(p.broll, map)
        _state.value = _state.value.copy(
            project = p, timeline = timeline, timeMap = map,
            canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
            brolls = brolls,
            selectedGroupId = _state.value.selectedGroupId?.takeIf { sel -> p.groups.any { it.id == sel } },
            selectedGraphicId = _state.value.selectedGraphicId?.takeIf { sel -> p.graphics.any { it.id == sel } },
            selectedBRollId = _state.value.selectedBRollId?.takeIf { sel -> p.broll.any { it.id == sel } },
            selectedCut = _state.value.selectedCut?.takeIf { sel -> p.clips().any { it.startMs == sel } },
            selectedClip = _state.value.selectedClip?.let { sel -> p.clips().firstOrNull { it.startMs == sel.startMs && it.endMs == sel.endMs } },
            selectedCard = _state.value.selectedCard?.takeIf { (it == INTRO && p.intro != null) || (it == OUTRO && p.outro != null) },
        )
        loadBRollThumbs(p)
        // The screen being shown was removed or made shorter: go on from the video instead of a time that's gone.
        val card = cardAt
        if (card != null && !map.onCard(card)) {
            cardAt = null
            if (cardJob?.isActive == true) { cardJob?.cancel(); cardJob = null; _playing.value = false }
        }
        updatePlaylist(p, position?.let { map.toEdited(it) })
        syncClip()
        if (old != null && (old.backdrop != p.backdrop || old.backdropParts != p.backdropParts)) followBackdrop(p) else backdrops.follow(p)
        useCutouts(p)
        // Something the summary took out may be back (undo, a tool): its line then shows as on again.
        if (_briefRemoved.value.any { p.has(it) }) _briefRemoved.value = _briefRemoved.value.filterNot { p.has(it) }.toSet()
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
        commitLive()
        val p = _state.value.project ?: return
        if (saveJob?.isActive == true) {
            saveJob?.cancel()
            // In the app's scope: leaving the editor must not cancel the save.
            flushJob = appScope.launch { repo.save(p) }
        }
    }

    private var flushJob: Job? = null

    /** The same, for work that goes on with the saved project. */
    private suspend fun saveNow() {
        commitLive()
        if (saveJob?.isActive != true) return
        saveJob?.cancel()
        _state.value.project?.let { repo.save(it) }
        _state.value = _state.value.copy(saving = false)
    }

    /** Saves, waits for it, then goes on (the export screen reads the project from storage). */
    fun flushThen(next: () -> Unit) {
        flush()
        viewModelScope.launch { flushJob?.join(); next() }
    }

    /** Back from the export screen: its choices (quality, frame, voice) belong to the open project too. */
    fun pullExportSettings() {
        val p = _state.value.project ?: return
        if (addJob?.isActive == true || saveJob?.isActive == true || flushJob?.isActive == true) return
        val saved = repo.get(id) ?: return
        val next = p.copy(export = saved.export, audio = saved.audio, status = saved.status, lastExportUri = saved.lastExportUri)
        // The frame's shape is an edit like any other, so undo takes it back.
        if (next != p) apply(next, pushHistory = next.export.frame != p.export.frame, save = false)
    }

    private inline fun edit(transform: (Project) -> Project) {
        val p = _state.value.project ?: return
        val next = transform(p)
        if (next != p) apply(next)
    }

    fun undo() {
        commitLive()
        val prev = undo.removeLastOrNull() ?: return
        val now = _state.value.project
        now?.let { redo.addLast(it) }
        apply(prev.keeping(now), pushHistory = false)
    }

    /** What isn't an edit stays as it is through undo and redo: the found face, export choices, what was seen. */
    private fun Project.keeping(now: Project?): Project = if (now == null) this else copy(
        track = now.track ?: track,
        briefSeen = now.briefSeen,
        // The chat calls them by number, so none ever goes missing or changes places.
        pictures = now.pictures,
        brollPrompted = now.brollPrompted,
        export = now.export.copy(frame = export.frame),
        status = now.status,
        lastExportUri = now.lastExportUri,
    )

    fun redo() {
        commitLive()
        val next = redo.removeLastOrNull() ?: return
        val now = _state.value.project
        now?.let { undo.addLast(it) }
        apply(next.keeping(now), pushHistory = false)
    }

    /** Only one thing is selected at a time; the bottom toolbar switches to its actions. */
    fun select(groupId: String?) {
        _state.value = _state.value.copy(selectedGroupId = groupId, selectedBRollId = null, selectedGraphicId = null, selectedClip = null, selectedCard = null, selectedCut = null)
    }

    fun clearSelection() {
        _state.value = _state.value.copy(selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedClip = null, selectedCard = null, selectedCut = null)
    }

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
        if (nextStart - prevEnd < 120) return@edit p // no room between its neighbours
        val start = s.coerceIn(prevEnd, nextStart - 120)
        val end = e.coerceIn(start + 120, nextStart)
        p.copy(groups = p.groups.toMutableList().apply { this[i] = CaptionGrouper.retime(this[i], start, end) })
    }

    /** A new caption where nothing is said yet. Where one already is, that one is picked instead. Returns the caption picked. */
    fun addCaptionAtPlayhead(): String? {
        val p = _state.value.project ?: return null
        pause()
        val src = _state.value.timeMap.toSource(editedPosition())
        val room = com.reelcap.app.caption.CaptionEdits.roomAt(p.groups, src, p.trim?.endMs ?: p.durationMs)
        if (room == null) {
            val near = p.groups.firstOrNull { src >= it.startMs && src < it.endMs } ?: p.groups.minByOrNull { kotlin.math.abs(it.startMs - src) }
            _message.value = "There's already a caption here. Edit it, or move the playhead to a quiet spot."
            select(near?.id)
            return near?.id
        }
        val (start, end) = room
        val mid = (start + end) / 2
        val g = CaptionGroup(UUID.randomUUID().toString(), listOf(Word("New", start, mid), Word("caption", mid, end)))
        edit { it.copy(groups = (it.groups + g).sortedBy { c -> c.startMs }) }
        select(g.id)
        return g.id
    }

    /** How many times something is said in the captions and titles. */
    fun countWords(find: String): Int = _state.value.project?.let { com.reelcap.app.caption.CaptionEdits.count(it, find) } ?: 0

    /** Fixes a word everywhere at once, such as a name that was heard wrong. */
    fun replaceWords(find: String, with: String) {
        val n = countWords(find)
        if (n == 0) return
        edit { com.reelcap.app.caption.CaptionEdits.replace(it, find, with) }
        _message.value = if (n == 1) "Changed 1 word." else "Changed it in $n places."
        com.reelcap.app.analytics.Analytics.event("caption_replace")
    }

    fun setStyle(style: CaptionStyle) = edit { p -> p.withCaptionStyle(style) }

    /** A whole-video edit style in one tap; one undo puts it back. */
    fun applyEditStyle(style: com.reelcap.app.data.EditStyle) {
        edit { p -> com.reelcap.app.data.EditStyles.apply(p, style) }
        com.reelcap.app.analytics.Analytics.event("edit_style", style.name.lowercase())
    }

    // ------------------------------------------------------------ trim / silences / zoom / audio / effects

    fun setTrim(startMs: Long, endMs: Long) = edit { p ->
        if (p.durationMs < 1000) return@edit p // too short to trim
        val start = startMs.coerceIn(0, p.durationMs - 500)
        val t = Segment(start, endMs.coerceIn(start + 500, p.durationMs))
        p.copy(trim = if (t.startMs <= 0 && t.endMs >= p.durationMs) null else t).withDerived()
    }

    // ------------------------------------------------------------ clips: split, delete, speed, edges

    /** The clip under an edited time. */
    private fun clipAt(p: Project, editedMs: Long): Segment? {
        val src = _state.value.timeMap.toSource(editedMs)
        val clips = p.clips()
        return clips.firstOrNull { src >= it.startMs && src < it.endMs } ?: clips.minByOrNull { minOf(kotlin.math.abs(it.startMs - src), kotlin.math.abs(it.endMs - src)) }
    }

    /** Picks the video clip under a time on the timeline (its actions show in the toolbar). */
    fun selectClipAt(editedMs: Long) {
        val p = _state.value.project ?: return
        pause()
        _state.value = _state.value.copy(selectedClip = clipAt(p, editedMs), selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedCard = null, selectedCut = null)
    }

    /** Cuts the video in two at the playhead, like a razor; the left part stays picked. */
    fun splitAtPlayhead() {
        val p = _state.value.project ?: return
        pause()
        val map = _state.value.timeMap
        if (map.onCard(editedPosition())) {
            _message.value = "Move the playhead onto the video to split it."
            return
        }
        val src = map.toSource(editedPosition())
        val clip = p.clips().firstOrNull { src >= it.startMs && src < it.endMs } ?: return
        if (src - clip.startMs < 200 || clip.endMs - src < 200) {
            _message.value = "Move the playhead a little away from the clip's edge to split."
            return
        }
        edit { it.copy(splits = (it.splits + src).distinct().sorted()).withDerived() }
        _state.value = _state.value.copy(selectedClip = Segment(clip.startMs, src, clip.speed), selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedCard = null, selectedCut = null)
        com.reelcap.app.analytics.Analytics.event("clip_split")
    }

    /** Removes a clip from the video. Captions, pop-ups and B-roll on it go with it; undo brings it all back. */
    fun deleteClip(clip: Segment) {
        val p = _state.value.project ?: return
        if (p.clips().size <= 1) {
            _message.value = "Split the video first, then delete the part you don't want."
            return
        }
        edit { it.copy(removed = it.removed + Segment(clip.startMs, clip.endMs)).withDerived() }
        _state.value = _state.value.copy(selectedClip = null)
        com.reelcap.app.analytics.Analytics.event("clip_delete")
    }

    /** Plays a clip faster or slower (0.25x to 4x). The sound keeps its pitch. */
    fun setClipSpeed(clip: Segment, speed: Float) {
        val sp = speed.coerceIn(0.25f, 4f)
        edit { p ->
            // Only this clip changes: a speed shared with a neighbour (split later) keeps its other part.
            val others = p.speeds.flatMap { r ->
                if (r.endMs <= clip.startMs || r.startMs >= clip.endMs) listOf(r)
                else listOfNotNull(
                    Segment(r.startMs, clip.startMs, r.speed).takeIf { it.durationMs > 0 },
                    Segment(clip.endMs, r.endMs, r.speed).takeIf { it.durationMs > 0 },
                )
            }
            val next = if (sp == 1f) others else others + Segment(clip.startMs, clip.endMs, sp)
            p.copy(speeds = next.sortedBy { it.startMs }).withDerived()
        }
        _state.value = _state.value.copy(selectedClip = clip.copy(speed = sp))
        com.reelcap.app.analytics.Analytics.event("clip_speed", sp.toString())
    }

    /**
     * Drags a clip's edge to a new SOURCE time. The first clip's start and the last clip's end
     * trim (or extend) the video; an edge between two clips moves where they meet.
     */
    fun moveClipEdge(clip: Segment, startEdge: Boolean, sourceMs: Long) {
        val p = _state.value.project ?: return
        val old = if (startEdge) clip.startMs else clip.endMs
        val b = p.trim ?: Segment(0, p.durationMs)
        val points = (listOf(b.startMs) + p.splits.filter { it > b.startMs + 100 && it < b.endMs - 100 }.sorted() + b.endMs).distinct()
        val i = points.indexOf(old)
        if (i < 0) return
        val lo = if (i == 0) 0L else points[i - 1] + 200
        val hi = if (i == points.lastIndex) p.durationMs else points[i + 1] - 200
        if (lo > hi) return
        val new = sourceMs.coerceIn(lo, hi)
        if (new == old) return
        fun Segment.moved() = copy(startMs = if (startMs == old) new else startMs, endMs = if (endMs == old) new else endMs)
        edit { q ->
            var trim = q.trim ?: Segment(0, q.durationMs)
            var splits = q.splits
            when (i) {
                0 -> trim = trim.copy(startMs = new)
                points.lastIndex -> trim = trim.copy(endMs = new)
                else -> splits = splits.map { if (it == old) new else it }
            }
            q.copy(
                trim = trim.takeUnless { it.startMs <= 0 && it.endMs >= q.durationMs },
                splits = splits.sorted(),
                removed = q.removed.map { it.moved() }.filter { it.durationMs > 0 },
                speeds = q.speeds.map { it.moved() }.filter { it.durationMs > 0 },
                looks = q.looks.map { l -> l.copy(startMs = if (l.startMs == old) new else l.startMs, endMs = if (l.endMs == old) new else l.endMs) }.filter { it.endMs > it.startMs },
                transitions = q.transitions.map { if (it.atMs == old) it.copy(atMs = new) else it },
                order = q.order.map { if (it == old) new else it },
            ).withDerived()
        }
        val moved = if (startEdge) clip.copy(startMs = new) else clip.copy(endMs = new)
        _state.value = _state.value.copy(selectedClip = _state.value.project?.clips()?.firstOrNull { it.startMs == moved.startMs && it.endMs == moved.endMs } ?: moved)
    }

    /** Carries a clip to another place in the video (long press on the timeline). */
    fun moveClip(clip: Segment, toIndex: Int) {
        val p = _state.value.project ?: return
        val cs = p.orderedClips()
        val from = cs.indexOfFirst { it.startMs == clip.startMs }
        if (from < 0 || from == toIndex.coerceIn(0, cs.lastIndex)) return
        val list = cs.toMutableList()
        val c = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), c)
        val order = list.map { it.startMs }
        edit { it.copy(order = if (order == it.clips().map { x -> x.startMs }) emptyList() else order).withDerived() }
        val moved = _state.value.project?.clips()?.firstOrNull { it.startMs == clip.startMs }
        _state.value = _state.value.copy(selectedClip = moved)
        moved?.let { m -> _state.value.timeMap.rangeOf(m.startMs, m.endMs)?.let { seekEdited(it.first) } }
        com.reelcap.app.analytics.Analytics.event("clip_move")
    }

    // ------------------------------------------------------------ clips: volume, framing, transitions

    /** The clip a tool works on: the picked one, else the one under the playhead. */
    fun workingClip(): Segment? {
        val s = _state.value
        return s.selectedClip ?: s.project?.let { clipAt(it, editedPosition()) }
    }

    /** Picks the clip a tool is about to change and makes sure it's the one on screen. */
    fun focusClip() {
        val p = _state.value.project ?: return
        val clip = _state.value.selectedClip ?: clipAt(p, editedPosition()) ?: return
        _state.value = _state.value.copy(selectedClip = clip, selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedCard = null, selectedCut = null)
        val r = _state.value.timeMap.rangeOf(clip.startMs, clip.endMs) ?: return
        val pos = editedPosition()
        if (pos < r.first || pos >= r.second) { pause(); seekEdited(r.first + 20) }
    }

    /** Picks the clip under the playhead, for a tool that works on one clip while the playhead is moved. */
    fun pickClipHere() {
        val s = _state.value
        val clip = clipAt(s.project ?: return, editedPosition()) ?: return
        if (clip.startMs != s.selectedClip?.startMs) _state.value = s.copy(selectedClip = clip)
    }

    /** How loud a clip sounds while the slider moves; [setClipVolume] keeps it. */
    fun hearVolume(volume: Float) {
        val a = _state.value.project?.audio ?: return
        setLoudness(if (a.keepOriginal) a.volume * volume else 0f)
    }

    /** Makes a clip (every clip if null) quieter, louder or silent. */
    fun setClipVolume(clip: Segment?, volume: Float) {
        edit { p ->
            val clips = clip?.let { listOf(it) } ?: p.clips()
            p.copy(looks = clips.fold(p.looks) { l, c -> com.reelcap.app.data.Framing.with(l, c) { it.copy(volume = volume) } }).withDerived()
        }
        syncClip()
        com.reelcap.app.analytics.Analytics.event("clip_volume")
    }

    /** Moves, resizes, turns or mirrors a clip while a finger is down; [commitLive] keeps it. */
    fun frameLive(clip: Segment, change: (com.reelcap.app.data.ClipLook) -> com.reelcap.app.data.ClipLook) =
        editLive { it.copy(looks = com.reelcap.app.data.Framing.with(it.looks, clip, change)) }

    fun setFrame(clip: Segment, change: (com.reelcap.app.data.ClipLook) -> com.reelcap.app.data.ClipLook) =
        edit { it.copy(looks = com.reelcap.app.data.Framing.with(it.looks, clip, change)) }

    /** Gives every clip the framing of this one. */
    fun useFrameEverywhere(clip: Segment) {
        edit { p ->
            val from = p.lookAt((clip.startMs + clip.endMs) / 2)
            p.copy(looks = p.clips().fold(p.looks) { l, c ->
                com.reelcap.app.data.Framing.with(l, c) { it.copy(zoom = from?.zoom ?: 1f, x = from?.x ?: 0f, y = from?.y ?: 0f, rotation = from?.rotation ?: 0f, flip = from?.flip ?: false) }
            })
        }
        _message.value = "Every clip now looks like this one."
    }

    fun setFrameShape(mode: com.reelcap.app.data.FrameMode) {
        edit { it.copy(export = it.export.copy(frame = mode)) }
        com.reelcap.app.analytics.Analytics.event("frame", mode.name.lowercase())
    }

    fun setCanvas(canvas: com.reelcap.app.data.CanvasSettings) = edit { it.copy(canvas = canvas) }

    /** Opens the transitions on a cut (the nearest one if null). */
    fun selectCut(atMs: Long?) {
        pause()
        val s = _state.value
        val p = s.project ?: return
        val cuts = p.orderedClips().drop(1)
        val pos = editedPosition()
        val at = cuts.firstOrNull { it.startMs == atMs }
            ?: cuts.minByOrNull { c -> s.timeMap.rangeOf(c.startMs, c.endMs)?.let { kotlin.math.abs(it.first - pos) } ?: Long.MAX_VALUE }
        clearSelection()
        _state.value = _state.value.copy(selectedCut = at?.startMs)
    }

    /** The transition into the clip that starts at [atMs], or at every cut if null; then plays through it. */
    fun setTransition(atMs: Long?, kind: com.reelcap.app.data.TransitionKind) {
        edit { p ->
            val cuts = p.orderedClips().drop(1).map { it.startMs }.filter { atMs == null || it == atMs }
            p.copy(transitions = p.transitions.filterNot { it.atMs in cuts } + if (kind == com.reelcap.app.data.TransitionKind.NONE) emptyList() else cuts.map { com.reelcap.app.data.ClipTransition(it, kind) })
        }
        playCut(atMs ?: _state.value.selectedCut)
        com.reelcap.app.analytics.Analytics.event("transition", kind.name.lowercase())
    }

    /** Plays through a cut. */
    fun playCut(atMs: Long?) {
        val s = _state.value
        val clip = s.project?.clips()?.firstOrNull { it.startMs == atMs } ?: return
        s.timeMap.rangeOf(clip.startMs, clip.endMs)?.let { playFrom(it.first - 900) }
    }

    // ------------------------------------------------------------ save this frame

    private val _savingFrame = MutableStateFlow(false)
    val savingFrame: StateFlow<Boolean> = _savingFrame.asStateFlow()

    /** Puts what's on screen into the gallery as a picture. */
    fun saveFrame() {
        val p = _state.value.project ?: return
        if (_savingFrame.value) return
        pause()
        val t = editedPosition()
        _savingFrame.value = true
        viewModelScope.launch {
            try {
                frameSaver.save(p, t)
                _message.value = "Saved to your gallery. You can use it as your cover."
                com.reelcap.app.analytics.Analytics.event("frame_saved")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                com.reelcap.app.analytics.Analytics.error(e, "save frame")
                _message.value = (e as? com.reelcap.app.render.ExportFailure)?.message ?: com.reelcap.app.data.UserErrors.message(e, "Couldn't save this frame. Try again.")
            } finally {
                _savingFrame.value = false
            }
        }
    }

    fun say(message: String) { _message.value = message }

    /** Progress while a clip is being added (0..1 and what is happening), null otherwise. */
    private val _adding = MutableStateFlow<Pair<Float, String>?>(null)
    val adding: StateFlow<Pair<Float, String>?> = _adding.asStateFlow()
    private var addJob: Job? = null

    /** Adds another video to the end; it gets captions and becomes a clip of its own. */
    fun addClip(uri: Uri) {
        if (addJob?.isActive == true) return
        pause()
        // Their answers are about the video as it was before the clip.
        pausesJob?.cancel()
        followJob?.cancel()
        flush()
        _adding.value = 0f to "Adding your clip"
        addJob = viewModelScope.launch {
            try {
                // Write any pending edit first, so the clip is added to the latest version.
                _state.value.project?.let { withContext(Dispatchers.IO) { repo.save(it) } }
                val before = _state.value.project?.durationMs
                val result = clipAppender.append(id, uri) { f, what -> _adding.value = f to what }
                val next = result.project
                // The video file changed under the old edits' history, so undo starts fresh from here.
                undo.clear(); redo.clear()
                playlistKey = null
                player.stop()
                player.clearMediaItems()
                apply(next, pushHistory = false, save = false)
                previewCopy.start(next)
                next.clips().firstOrNull { it.startMs == before }?.let { c ->
                    _state.value = _state.value.copy(selectedClip = c, selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedCard = null)
                    _state.value.timeMap.rangeOf(c.startMs, c.endMs)?.let { seekEdited(it.first) }
                }
                launch(Dispatchers.IO) { AudioAnalysis.readFloats(repo.waveformFile(id))?.let { _waveform.value = it } }
                launch(Dispatchers.IO) { loadFilmstrip(next) }
                if (!result.captioned) _message.value = "Clip added, but its captions couldn't be made. Add them from the Captions tool."
                if (result.musicRemoved) _musicRemovedNotice.value = true
                else if (result.captioned) _message.value = "Clip added at the end. Long press it on the timeline to move it."
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Stopped part way: the video may already be the joined one, so take the saved project.
                viewModelScope.launch { repo.load(id)?.let { saved -> playlistKey = null; apply(saved, pushHistory = false, save = false) } }
                throw e
            } catch (e: Exception) {
                com.reelcap.app.analytics.Analytics.error(e, "add clip")
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add that clip. Try a different video.")
                // The joined file may already be in place: reload what was saved.
                repo.load(id)?.let { saved ->
                    if (saved != _state.value.project) { playlistKey = null; apply(saved, pushHistory = false, save = false) }
                }
            } finally {
                _adding.value = null
            }
        }
    }

    fun cancelAddClip() { addJob?.cancel() }

    /** Brings back every clip the user deleted. */
    fun restoreClips() = edit { it.copy(removed = emptyList()).withDerived() }

    /** Turning it on looks for the pauses again, so a video captioned by an older version gets them too. */
    fun setCutSilences(on: Boolean) {
        edit { it.cuttingPauses(on) }
        if (on) findPauses(silenceThreshold)
    }

    fun setCutFillers(on: Boolean) = edit { it.copy(cutFillers = on).withDerived() }

    /** The "How much to cut" slider: finds the pauses again at that strength. */
    fun redetectSilences(db: Float) = viewModelScope.launch {
        settings.setSilenceThreshold(db)
        findPauses(db, undoable = true).join()
    }

    /** Jump-cut pacing: finds the pauses again with the shorter limit, then cuts them. */
    fun setTightPacing(on: Boolean) {
        edit { it.copy(tightPacing = on) }
        findPauses(silenceThreshold)
    }

    private var pausesJob: Job? = null

    /** [undoable]: a step of its own. Otherwise it belongs to the switch that asked for it, and one undo takes both back. */
    private fun findPauses(db: Float, undoable: Boolean = false): Job {
        pausesJob?.cancel()
        return viewModelScope.launch {
            val found = withContext(Dispatchers.Default) {
                val pcm = AudioAnalysis.readFloats(repo.pcmFile(id)) ?: return@withContext null
                val p = _state.value.project ?: return@withContext null
                val strength = com.reelcap.app.audio.PauseFinder.strength(db)
                pauses.listen(id, pcm, strength, p.musicRemoved)
                    .pauses(p.tightPacing, strength, p.groups.flatMap { it.words }, com.reelcap.app.audio.PauseFinder.pacing(), p.durationMs)
            } ?: return@launch
            val now = _state.value.project ?: return@launch
            if (now.silences != found) apply(now.copy(silences = found).withDerived(), pushHistory = undoable)
        }.also { pausesJob = it }
    }

    fun addZoomAtPlayhead() = edit { p ->
        val src = _state.value.timeMap.toSource(editedPosition())
        p.copy(zooms = (p.zooms + Zoom(UUID.randomUUID().toString(), src, auto = false)).sortedBy { it.atMs })
    }

    fun removeZoom(zoomId: String) = edit { p -> p.copy(zooms = p.zooms.filterNot { it.id == zoomId }) }

    // ------------------------------------------------------------ sound effects

    /** Sound effects for the preview: loaded once, played as the playhead passes each one. */
    // Lazy: init (above) starts the cue watcher before these lines run.
    private val soundPool: android.media.SoundPool by lazy {
        android.media.SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    }
    private val soundIds by lazy { HashMap<String, Int>() }

    private fun soundId(kind: String): Int? = soundIds[kind] ?: runCatching {
        context.assets.openFd(com.reelcap.app.data.SoundEffects.asset(kind)).use { fd -> soundPool.load(fd, 1) }
    }.getOrNull()?.also { soundIds[kind] = it }

    /** Plays a sound effect now (trying one in the Sounds panel, or as the playhead passes it). */
    fun playSound(kind: String, volume: Float = 1f) {
        val sid = soundId(kind) ?: return
        // A just-loaded sound isn't ready for a moment: try again shortly.
        if (soundPool.play(sid, volume, volume, 1, 0, 1f) == 0) viewModelScope.launch { delay(120); soundPool.play(sid, volume, volume, 1, 0, 1f) }
    }

    fun addSoundAtPlayhead(kind: String) {
        edit { p ->
            val src = _state.value.timeMap.toSource(editedPosition())
            p.copy(sfx = (p.sfx + com.reelcap.app.data.SoundCue(UUID.randomUUID().toString(), kind, src)).sortedBy { it.atMs })
        }
        playSound(kind)
        com.reelcap.app.analytics.Analytics.event("sound_added", kind)
    }

    fun removeSound(cueId: String) = edit { p -> p.copy(sfx = p.sfx.filterNot { it.id == cueId }) }

    fun setSoundVolume(cueId: String, volume: Float) = edit { p -> p.copy(sfx = p.sfx.map { if (it.id == cueId) it.copy(volume = volume.coerceIn(0.1f, 1f)) else it }) }

    /** Watches the playhead while the video plays and fires each sound effect it passes. */
    private fun startSoundCues() = viewModelScope.launch {
        var prev = -1L
        var loadedFor: List<com.reelcap.app.data.SoundCue>? = null
        while (true) {
            val cues = _state.value.project?.sfx
            // Load the sounds in use up front, so the first one isn't late.
            if (cues != null && cues !== loadedFor) { loadedFor = cues; cues.map { it.kind }.distinct().forEach { soundId(it) } }
            // Nothing to play: look again now and then instead of forty times a second.
            if (cues.isNullOrEmpty() || !player.isPlaying || cardAt != null) { prev = -1L; delay(if (cues.isNullOrEmpty()) 500 else 60); continue }
            delay(25)
            val src = _state.value.timeMap.toSource(editedPosition())
            // Only small steps forward: a seek or a jump over a cut doesn't fire what it skipped.
            if (prev >= 0 && src > prev && src - prev < 400) {
                cues.forEach { c -> if (c.atMs in (prev + 1)..src) playSound(c.kind, c.volume) }
            }
            prev = src
        }
    }

    fun setZoomScale(zoomId: String, scale: Float) = edit { p -> p.copy(zooms = p.zooms.map { if (it.id == zoomId) it.copy(scale = scale) else it }) }

    fun setAutoZoom(on: Boolean) = edit { p ->
        val manual = p.zooms.filterNot { it.auto }
        p.copy(autoZoom = on, zooms = if (on) (manual + EmphasisDetector.autoZooms(p.groups, p.titlesOn)).sortedBy { it.atMs } else manual)
    }

    fun setAudio(audio: AudioSettings) = edit { it.copy(audio = audio) }

    // ------------------------------------------------------------ motion graphics

    fun selectGraphic(id: String?) {
        _state.value = _state.value.copy(selectedGraphicId = id, selectedGroupId = null, selectedBRollId = null, selectedClip = null, selectedCard = null, selectedCut = null)
        if (id != null) pause()
        // Make sure the graphic is on screen so it can be moved and resized on the preview.
        val rg = _state.value.timeline.graphics.firstOrNull { it.g.id == id } ?: return
        val pos = editedPosition()
        if (pos < rg.startMs + 350 || pos >= rg.endMs - 250) {
            pause()
            seekEdited((rg.startMs + 900).coerceAtMost(rg.endMs - 300))
        }
    }

    private var liveBase: Project? = null

    /** Moves/resizes/rotates a graphic while a finger is down: cheap, no history or save until [commitGraphicTransform]. */
    fun transformGraphicLive(id: String, transform: (Graphic) -> Graphic) {
        val s = _state.value
        val p = s.project ?: return
        if (liveBase == null) liveBase = p
        val np = p.copy(graphics = p.graphics.map { if (it.id == id) transform(it).copy(auto = false) else it })
        val timeline = CaptionTimeline.of(np, s.timeMap)
        _state.value = s.copy(project = np, timeline = timeline)
    }

    fun commitGraphicTransform() {
        val base = liveBase ?: return
        liveBase = null
        val p = _state.value.project ?: return
        undo.addLast(base)
        if (undo.size > 100) undo.removeFirst()
        redo.clear()
        _state.value = _state.value.copy(canUndo = true, canRedo = false)
        scheduleSave(p)
    }

    // ------------------------------------------------------------ caption placement

    private val _placeScope = MutableStateFlow(PlaceScope.ALL)
    val placeScope: StateFlow<PlaceScope> = _placeScope.asStateFlow()
    fun setPlaceScope(scope: PlaceScope) { _placeScope.value = scope }

    private val _guides = MutableStateFlow<PlaceGuides?>(null)
    val guides: StateFlow<PlaceGuides?> = _guides.asStateFlow()
    fun showGuides(g: PlaceGuides?) { _guides.value = g }

    private var positionOpen = false
    private val idleGuides = PlaceGuides(centerX = false, lineY = null, showSafe = false)

    /** While the Position tool is open the caption keeps a light frame around it. */
    fun setPositionOpen(open: Boolean) {
        positionOpen = open
        _guides.value = if (open) idleGuides else null
    }

    fun endGuides() { _guides.value = if (positionOpen) idleGuides else null }

    /** If no caption is on screen, jump to the next one so there is something to place. */
    fun showACaption() {
        val tl = _state.value.timeline
        val pos = editedPosition()
        if (tl.groupAt(pos) != null) return
        val next = tl.groups.firstOrNull { it.startMs > pos } ?: tl.groups.lastOrNull() ?: return
        pause()
        seekEdited(next.startMs + ((next.endMs - next.startMs) / 2).coerceAtMost(400))
    }

    /** Counts snaps while dragging, so the screen can give a small tick each time. */
    val snaps = MutableStateFlow(0)
    fun snapTick() { snaps.value++ }

    /** The caption the "just this one" controls act on: the selected one, else the one under the playhead. */
    fun focusGroupId(): String? = _state.value.selectedGroupId?.takeIf { id -> _state.value.project?.groups?.any { it.id == id } == true }
        ?: _state.value.timeline.groupAt(editedPosition())?.first?.id

    fun placeOf(groupId: String?): CaptionPlace {
        val p = _state.value.project ?: return CaptionPlace()
        return p.groups.firstOrNull { it.id == groupId }?.place ?: p.style.basePlace
    }

    private fun placed(p: Project, scope: PlaceScope, groupId: String?, place: CaptionPlace): Project {
        val c = place.clamped()
        return if (scope == PlaceScope.ONE && groupId != null) p.copy(groups = p.groups.map { if (it.id == groupId) it.copy(place = c) else it })
        else p.copy(style = p.style.copy(place = c))
    }

    /** While a finger or slider is moving: cheap, no history or save until [commitLive]. */
    fun placeLive(scope: PlaceScope, groupId: String?, place: CaptionPlace) = editLive { placed(it, scope, groupId, place) }

    fun setPlace(scope: PlaceScope, groupId: String?, place: CaptionPlace) = edit { placed(it, scope, groupId, place) }

    /** One caption goes back to following all the others. */
    fun matchAll(groupId: String) = edit { p -> p.copy(groups = p.groups.map { if (it.id == groupId) it.copy(place = null) else it }) }

    /** This caption's spot becomes the spot for every caption. */
    fun useForAll(groupId: String) = edit { p ->
        val pl = p.groups.firstOrNull { it.id == groupId }?.place ?: return@edit p
        p.copy(style = p.style.copy(place = pl), groups = p.groups.map { it.copy(place = null) })
    }

    /** Every caption follows the shared placement again. */
    fun debugPlace(spec: String) {
        if (spec == "reset") { edit { p -> p.copy(style = p.style.copy(place = null), groups = p.groups.map { it.copy(place = null) }) }; return }
        val scope = if (spec.startsWith("one")) PlaceScope.ONE else PlaceScope.ALL
        val n = spec.substringAfter(':').split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (n.size < 3) return
        setPlaceScope(scope)
        setPlace(scope, if (scope == PlaceScope.ONE) focusGroupId() else null, CaptionPlace(n[0], n[1], n[2]))
    }

    fun lineUpAll() = edit { p -> p.copy(groups = p.groups.map { if (it.place != null) it.copy(place = null) else it }) }

    private val _faceProgress = MutableStateFlow<Float?>(null)
    val faceProgress: StateFlow<Float?> = _faceProgress.asStateFlow()

    /** Moves the captions that would sit on the speaker's face above or below it. */
    fun keepOffFace() {
        val p0 = _state.value.project ?: return
        if (_faceProgress.value != null) return
        com.reelcap.app.analytics.Analytics.event("captions_off_face")
        viewModelScope.launch {
            var track = p0.track
            if (track == null) {
                _faceProgress.value = 0f
                track = try {
                    com.reelcap.app.render.SubjectTracker.track(previewCopy.best(p0), p0.durationMs, p0.displayWidth, p0.displayHeight) { f -> _faceProgress.value = f }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } finally {
                    _faceProgress.value = null
                }
                if (track == null) { _message.value = "Couldn't find your face in this video."; return@launch }
                val withTrack = track
                _state.value.project?.let { apply(it.copy(track = withTrack), pushHistory = false) }
            }
            val t = track ?: return@launch
            var moved = 0
            edit { p ->
                val base = p.style.basePlace
                p.copy(groups = p.groups.map { g ->
                    val face = faceY(t, (g.startMs + g.endMs) / 2) ?: return@map g
                    val pl = g.place ?: base
                    if (kotlin.math.abs(face - pl.y) >= FACE_CLEAR) return@map g
                    moved++
                    g.copy(place = pl.copy(y = if (face < 0.5f) (face + FACE_CLEAR + 0.04f).coerceAtMost(0.86f) else (face - FACE_CLEAR - 0.04f).coerceAtLeast(0.14f)))
                })
            }
            _message.value = when {
                t.x.none { it >= 0f } -> "Couldn't find your face in this video."
                moved == 0 -> "Your captions are already clear of your face."
                moved == 1 -> "Moved 1 caption off your face."
                else -> "Moved $moved captions off your face."
            }
        }
    }

    private fun faceY(track: com.reelcap.app.data.SubjectTrack, sourceMs: Long): Float? {
        if (track.stepMs <= 0 || track.y.isEmpty()) return null
        val i = (sourceMs / track.stepMs).toInt().coerceIn(0, track.y.lastIndex)
        // Nearest sample with a face, within about a second.
        for (d in 0..4) {
            track.y.getOrNull(i - d)?.takeIf { it >= 0f }?.let { return it }
            track.y.getOrNull(i + d)?.takeIf { it >= 0f }?.let { return it }
        }
        return null
    }

    private fun editLive(transform: (Project) -> Project) {
        val s = _state.value
        val p = s.project ?: return
        if (liveBase == null) liveBase = p
        val np = transform(p)
        val timeline = CaptionTimeline.of(np, s.timeMap)
        _state.value = s.copy(project = np, timeline = timeline)
    }

    fun commitLive() = commitGraphicTransform()

    fun resetGraphicTransform(id: String) = updateGraphic(id) { it.copy(x = -1f, y = -1f, scale = 1f, rotation = 0f) }

    /** How fast a pop-up animates (0.5×–3×); replays it so the change can be seen. */
    fun setGraphicSpeed(id: String, speed: Float) {
        updateGraphic(id) { it.copy(animSpeed = speed.coerceIn(0.25f, 4f), auto = false) }
        com.reelcap.app.analytics.Analytics.event("pop_speed", formatSpeed(speed))
        val g = _state.value.project?.graphics?.firstOrNull { it.id == id } ?: return
        playFrom(_state.value.timeMap.toEdited(g.atMs) - 150)
    }

    // ---------------------------------------------------------------- Chat (AI plan)

    val chat: StateFlow<List<com.reelcap.app.smart.ChatRequest>> = chatStore.requests(id)
    val chatProgress: StateFlow<Map<String, Float>> = chatStore.progress
    val chatMemory: StateFlow<com.reelcap.app.smart.ChatMemory> = chatStore.memory(id)
    val hasAi: StateFlow<Boolean> = entitlements.hasAi
    val aiOffer: StateFlow<com.reelcap.app.data.AiOffer?> = entitlements.aiOffer
    val purchaseEvents: StateFlow<com.reelcap.app.data.PurchaseEvent?> = entitlements.events
    /** What's left of the AI plan for this video and this month. */
    /** New scenes Spark can still draw this month. */
    val scenesLeft: StateFlow<Int> = aiQuota.usage.map { aiQuota.scenesLeft(it) }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, aiQuota.scenesLeft())
    val aiCheck: StateFlow<com.reelcap.app.smart.AiQuota.Check> = aiQuota.usage
        .map { aiQuota.check(id) }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, aiQuota.check(id))

    /** The chat or the Scenes sheet was opened: show what is left on the subscription, not just on this phone. */
    fun refreshAiUsage() {
        if (hasAi.value) viewModelScope.launch { chatRunner.refreshUsage() }
    }

    fun buyAi(activity: android.app.Activity) {
        com.reelcap.app.analytics.Analytics.event("purchase_start", "ai")
        entitlements.launchAiPurchase(activity)
    }

    /** The last chat answer applied and the edit it made, so Undo on it undoes just that. */
    private val _chatUndo = MutableStateFlow<Pair<String, Project>?>(null)
    val chatUndoable: StateFlow<String?> = _chatUndo.map { it?.first }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    fun sendChat(text: String) {
        val sent = _attached.value
        if ((text.isBlank() && sent.isEmpty()) || !hasAi.value) return
        // Only the picture Edio asked for: what was waiting for it happens, and that isn't another request.
        val asked = chat.value.lastOrNull()?.takeIf { it.needs.isNotEmpty() }
        if (text.isBlank() && asked != null) { _attached.value = emptyList(); giveChatPicture(asked.id, sent.first()); return }
        if (!aiQuota.take(id)) { _message.value = aiQuota.check(id).why; return }
        _attached.value = emptyList()
        viewModelScope.launch {
            // The answer is worked out from the saved project: what was just added has to be in it.
            saveNow()
            chatStore.send(id, text.ifBlank { if (sent.size == 1) "Add this picture to my video" else "Add these pictures to my video" }, counted = true, pictures = sent)
            chatRunner.kick(id)
        }
        com.reelcap.app.analytics.Analytics.event("chat_send", if (sent.isEmpty()) null else "picture")
    }

    /** Pictures waiting next to the message being written, by their number in the project. */
    private val _attached = MutableStateFlow<List<Int>>(emptyList())
    val attached: StateFlow<List<Int>> = _attached.asStateFlow()

    fun attachPictures(uris: List<android.net.Uri>) {
        viewModelScope.launch {
            for (uri in uris.take(MAX_ATTACHED - _attached.value.size)) takePicture(uri)?.let { _attached.value += it }
        }
    }

    /** Takes a picture away from the message again. The newest one also leaves the project when nothing uses it. */
    fun dropAttached(n: Int) {
        _attached.value -= n
        val p = _state.value.project ?: return
        val pic = p.pictures.getOrNull(n - 1) ?: return
        if (n != p.pictures.size || p.graphics.any { it.file == pic.file } || p.uses(pic)) return
        keepPictures(p.pictures.dropLast(1))
        appScope.launch(Dispatchers.IO) { repo.pictureFile(id, pic.file).delete() }
    }

    /** The picture a chat answer asked for was picked. */
    fun giveChatPicture(requestId: String, uri: android.net.Uri) {
        viewModelScope.launch { takePicture(uri)?.let { giveChatPicture(requestId, it) } }
    }

    private fun giveChatPicture(requestId: String, n: Int) {
        viewModelScope.launch {
            // From here it is an answer like any other, and is applied like one.
            chatStore.givePicture(id, requestId, n) { needs -> if (needs.any { it.startsWith("background") }) "Got it. It's going behind you now." else "Got it. It's in your video." }
            com.reelcap.app.analytics.Analytics.event("chat_picture_given")
        }
    }

    fun stopChat() { viewModelScope.launch { chatRunner.stop(id) } }

    fun clearChat() {
        viewModelScope.launch { chatRunner.stop(id); chatStore.clear(id) }
        _chatUndo.value = null
    }

    /** The editor is on screen (a finished answer then needs no notification). */
    fun setEditorVisible(on: Boolean) = chatStore.setVisible(id, on)

    private suspend fun applyChat(r: com.reelcap.app.smart.ChatRequest) {
        // While a clip is being added the project is about to be replaced: the answer goes onto the new one.
        addJob?.join()
        val p = _state.value.project ?: return
        val out = try {
            com.reelcap.app.smart.ChatPlanner.apply(r.answer, p)
        } catch (e: Exception) {
            android.util.Log.w("EdioChat", "Chat apply failed", e)
            null
        }
        if (out != null && out.project != p) {
            apply(out.project)
            _chatUndo.value = r.id to out.project
        }
        chatStore.updateOne(id, r.id) { it.copy(applied = true, changes = out?.changes ?: emptyList()) }
    }

    /** Undoes a chat answer, if nothing was edited after it. */
    fun undoChat(requestId: String) {
        val (rid, after) = _chatUndo.value ?: return
        if (rid != requestId) return
        // Pictures that were only sent didn't change the video.
        if (_state.value.project?.copy(pictures = after.pictures) != after) {
            _message.value = "You changed the video after that. Use Undo in the editor to go back."
            return
        }
        undo()
        _chatUndo.value = null
        viewModelScope.launch { chatStore.updateOne(id, requestId) { it.copy(changes = emptyList(), reply = it.reply + " (undone)") } }
    }

    fun setGraphicLook(look: com.reelcap.app.data.GraphicLook) = edit { it.copy(effects = it.effects.copy(graphicLook = look)) }

    /** What the app puts over the video by itself. */
    fun setAutoAdds(kind: AutoAdds) {
        edit { p ->
            GraphicDetector.refreshed(p.copy(autoTitles = kind == AutoAdds.TITLES, autoGraphics = kind != AutoAdds.NONE))
        }
        com.reelcap.app.analytics.Analytics.event("auto_adds", kind.name.lowercase())
    }

    /** Full-screen scenes the app adds by itself. */
    fun setAutoScenes(on: Boolean) {
        edit { p -> GraphicDetector.refreshed(p.copy(autoScenes = on)) }
        com.reelcap.app.analytics.Analytics.event("auto_scenes", if (on) "on" else "off")
    }

    /** Adds a full-screen scene at the playhead, selects it so its words can be typed, and plays it once. */
    fun addSceneAtPlayhead(kind: Int) {
        val map = _state.value.timeMap
        val pos = editedPosition()
        // On a title card the scene goes to the nearest part of the video.
        val g = newScene(kind, UUID.randomUUID().toString().take(10), map.toSource(pos))
        // Near the end it starts earlier, so all of it fits.
        val start = pos.coerceAtMost(map.videoEndMs - g.durationMs).coerceAtLeast(map.leadMs)
        val scene = g.copy(atMs = map.toSource(start))
        edit { p -> p.copy(graphics = (p.graphics + scene).sortedBy { it.atMs }) }
        com.reelcap.app.analytics.Analytics.event("scene_added", GraphicType.SCENE.designs[kind])
        selectGraphic(scene.id)
        playGraphic(scene)
    }

    /** The start of a chat request for a new screen at the playhead, naming the words said there. */
    fun drawRequest(): String {
        val at = _state.value.timeMap.toSource(editedPosition())
        val words = _state.value.project?.groups?.flatMap { it.words }.orEmpty()
        val near = words.dropWhile { it.endMs < at }.take(5).ifEmpty { words.takeLast(5) }.joinToString(" ") { it.text.trim() }.trim(' ', ',', '.', '!', '?')
        return if (near.isEmpty()) "Draw a new full-screen scene of " else "Draw a new full-screen scene when I say \"$near\": "
    }

    /** Plays [g] from just before it starts. */
    fun playGraphic(g: Graphic) = playFrom(if (g.always) editedPosition() else _state.value.timeMap.toEdited(g.atMs) - 200)

    /** Adds a graphic at the playhead and jumps a little past its pop-in so it is visible. */
    fun addGraphicAtPlayhead(type: GraphicType) {
        val pos = editedPosition()
        val src = _state.value.timeMap.toSource(pos)
        val g = when (type) {
            GraphicType.CHART -> Graphic(UUID.randomUUID().toString().take(10), type, src, value = 50_000.0, fromValue = 10_000.0, prefix = "$", label = "REVENUE", auto = false)
            GraphicType.COUNTER -> Graphic(UUID.randomUUID().toString().take(10), type, src, value = 3.0, label = "TIPS", auto = false)
            GraphicType.PERCENT -> Graphic(UUID.randomUUID().toString().take(10), type, src, value = 80.0, suffix = "%", auto = false)
            GraphicType.STEP -> Graphic(UUID.randomUUID().toString().take(10), type, src, value = 1.0, label = "FIRST STEP", auto = false)
            GraphicType.CALLOUT -> Graphic(UUID.randomUUID().toString().take(10), type, src, value = 0.0, label = "IMPORTANT", auto = false)
            GraphicType.TEXT -> Graphic(UUID.randomUUID().toString().take(10), type, src, 3000, label = "Your text", auto = false, design = 0)
            GraphicType.COMPARE -> Graphic(UUID.randomUUID().toString().take(10), type, src, 3000, value = 50_000.0, fromValue = 10_000.0, prefix = "$", label = "Before | After", auto = false)
            GraphicType.RATING -> Graphic(UUID.randomUUID().toString().take(10), type, src, 2600, value = 4.8, fromValue = 5.0, label = "Customer rating", auto = false)
            GraphicType.SOCIAL -> Graphic(UUID.randomUUID().toString().take(10), type, src, 2800, value = 10_000.0, label = "@" + (_state.value.project?.name ?: "you").lowercase().filter { it.isLetterOrDigit() }.take(14).ifEmpty { "you" }, auto = false)
            GraphicType.LIST -> Graphic(UUID.randomUUID().toString().take(10), type, src, 3600, label = "First point\nSecond point\nThird point", auto = false)
            GraphicType.CTA -> Graphic(UUID.randomUUID().toString().take(10), type, src, 2600, label = "Follow for more", auto = false)
            GraphicType.QUOTE -> Graphic(UUID.randomUUID().toString().take(10), type, src, 3600, label = "Your quote here", auto = false)
            GraphicType.TOPIC -> Graphic(UUID.randomUUID().toString().take(10), type, src, 2800, label = "Business idea", suffix = "lightbulb", design = 1, auto = false)
            GraphicType.SCENE -> newScene(0, UUID.randomUUID().toString().take(10), src)
            GraphicType.IMAGE -> return // needs a file: see placePicture
            GraphicType.TITLE -> Graphic(
                UUID.randomUUID().toString().take(10), type, src, 2600, auto = false, design = 0,
                rows = listOf(com.reelcap.app.data.TitleRow("Your title"), com.reelcap.app.data.TitleRow("goes here", com.reelcap.app.data.TitleKind.BIG, atMs = 400)),
            )
        }
        edit { p -> p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }) }
        selectGraphic(g.id)
        pause()
        seekEdited(pos + 1300)
    }

    /** Screenshot runs: a fresh graphic of [type] with [design], shown mid-animation without the selection frame. */
    /** Test builds: takes the B-roll out so an export shows the speaker edit itself. */
    fun debugClearBroll() = edit { it.copy(broll = emptyList(), graphics = it.graphics.filter { g -> g.type != GraphicType.TEXT }) }

    fun debugAddGraphic(type: GraphicType, design: Int, intoMs: Long = 1600, label: String = "") {
        edit { p -> p.copy(graphics = emptyList()) }
        addGraphicAtPlayhead(type)
        val id = _state.value.selectedGraphicId ?: return
        // Always at 1 s, so repeated calls never run past the end of a short video.
        val at = _state.value.timeMap.toSource(1000)
        // A topic can be named ("Pets"), taking that topic's icon and notifications.
        val topic = if (label.isNotBlank()) com.reelcap.app.caption.TopicDetector.lookup(label) else null
        // 100 and up are the designs that came over the air.
        if (type == GraphicType.SCENE) updateGraphic(id) { newScene(design, it.id, it.atMs) }
        val live = if (design >= 100) com.reelcap.app.data.PopupDesigns.forType(type).getOrNull(design - 100) else null
        updateGraphic(id) { g -> g.copy(design = design, atMs = at, live = live).let { if (topic != null) it.copy(label = topic.first, suffix = topic.second) else it } }
        clearSelection()
        pause()
        seekEdited(1000 + intoMs)
    }

    /** Free text on the video, placed at the playhead and selected so it can be dragged into place. */
    fun addTextAtPlayhead(text: String) {
        val clean = text.trim().take(80)
        if (clean.isEmpty()) return
        val pos = editedPosition()
        val src = _state.value.timeMap.toSource(pos)
        val g = Graphic(UUID.randomUUID().toString().take(10), GraphicType.TEXT, src, 3000, label = clean, auto = false, design = 0)
        edit { p -> p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }) }
        pause()
        seekEdited(pos + 700)
        selectGraphic(g.id)
    }

    // ------------------------------------------------------------ text and stickers

    /**
     * Words typed in the Text panel, shown on the video letter by letter. The first letter puts a new text at the
     * playhead (unless one is picked); [commitText] keeps it, or takes it away again if nothing was left in it.
     */
    fun typeText(text: String) {
        val words = text.take(160)
        val sel = _state.value.selectedGraphic?.takeIf { it.isText }
        if (sel != null) { transformGraphicLive(sel.id) { it.copy(label = words) }; return }
        if (words.isBlank()) return
        pause()
        val pos = editedPosition()
        val map = _state.value.timeMap
        val g = Graphic(UUID.randomUUID().toString().take(10), GraphicType.TEXT, map.toSource(pos.coerceIn(map.leadMs, (map.videoEndMs - 700).coerceAtLeast(map.leadMs))), 3000, label = words, auto = false, design = 0)
        editLive { p -> p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }) }
        _state.value = _state.value.copy(selectedGraphicId = g.id, selectedGroupId = null, selectedBRollId = null, selectedClip = null, selectedCard = null, selectedCut = null)
        // Past its pop-in, so it can be seen while it's typed.
        seekEdited(map.toEdited(g.atMs) + 700)
    }

    fun commitText(id: String) {
        val sel = _state.value.project?.graphics?.firstOrNull { it.id == id && it.isText }
        val base = liveBase
        if (sel == null || sel.label.isNotBlank() || base == null) { commitLive(); return }
        if (base.graphics.any { it.id == sel.id }) commitLive().also { removeGraphic(sel.id) }
        else { liveBase = null; apply(base, pushHistory = false, save = false) }
    }

    /** Puts an emoji on the video, or swaps the picked one for it. */
    fun placeSticker(emoji: String) {
        val sel = _state.value.selectedGraphic?.takeIf { it.isSticker }
        if (sel != null) { updateGraphic(sel.id) { it.copy(label = emoji) }; previewGraphic(sel, 700); return }
        val pos = editedPosition()
        val map = _state.value.timeMap
        val g = Graphic(UUID.randomUUID().toString().take(10), GraphicType.TEXT, map.toSource(pos), 3000, label = emoji, auto = false, design = com.reelcap.app.data.STICKER_DESIGN)
        edit { p -> p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }) }
        selectGraphic(g.id)
        com.reelcap.app.analytics.Analytics.event("sticker_added")
    }

    /** A phone notification dropping in from the top at the playhead, with words to change. */
    fun addNoticeAtPlayhead() {
        val g = Graphic(
            UUID.randomUUID().toString().take(10), GraphicType.TEXT, _state.value.timeMap.toSource(editedPosition()), 3200,
            label = "New message\nTap to see what it says", prefix = "Messages", suffix = "message", auto = false, design = com.reelcap.app.data.NOTICE_DESIGN,
        )
        edit { p -> p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }) }
        selectGraphic(g.id)
        playGraphic(g)
        com.reelcap.app.analytics.Analytics.event("notice_added")
    }

    /** A second one just like it, right after the first where there's room, otherwise just under it. */
    fun duplicateGraphic(id: String) {
        val s = _state.value
        val g = s.project?.graphics?.firstOrNull { it.id == id } ?: return
        // One that is on the whole time has no "after": its copy lies a little lower.
        if (g.always) {
            val copy = g.copy(id = UUID.randomUUID().toString().take(10), y = ((if (g.y >= 0f) g.y else 0.44f) + 0.12f).coerceAtMost(0.88f))
            edit { p -> p.copy(graphics = (p.graphics + copy).sortedBy { it.atMs }) }
            selectGraphic(copy.id)
            return
        }
        val shown = s.timeline.graphics.firstOrNull { it.g.id == id }
        val end = shown?.endMs ?: (s.timeMap.toEdited(g.atMs) + g.durationMs)
        // Two scenes in the same place look like one: a scene needs room of its own.
        if (g.isScene && end + 600 > s.timeMap.videoEndMs) { _message.value = "No room after this scene. Move it earlier, then copy it."; return }
        val copy = g.copy(id = UUID.randomUUID().toString().take(10), auto = false).let {
            if (end + 600 <= s.timeMap.videoEndMs) it.copy(atMs = s.timeMap.toSource(end))
            else it.copy(y = ((if (g.y >= 0f) g.y else 0.35f) + 0.12f).coerceAtMost(0.88f), x = if (g.x >= 0f) g.x else 0.5f)
        }
        edit { p -> p.copy(graphics = (p.graphics + copy).sortedBy { it.atMs }) }
        selectGraphic(copy.id)
        com.reelcap.app.analytics.Analytics.event("duplicate", g.type.name.lowercase())
    }

    fun updateGraphic(id: String, transform: (Graphic) -> Graphic) = edit { p ->
        p.copy(graphics = p.graphics.map { if (it.id == id) transform(it).copy(auto = false) else it })
    }

    /** Timeline drag: new EDITED start/end of a pop-up or text, so it can show longer or shorter. */
    fun retimeGraphic(id: String, editedStart: Long, editedEnd: Long) = edit { p ->
        val map = _state.value.timeMap
        p.copy(graphics = p.graphics.map {
            val dur = (editedEnd - editedStart).coerceIn(600, if (it.isPicture) map.editedDurationMs.coerceAtLeast(600) else 30_000)
            if (it.id == id) it.copy(atMs = map.toSource(editedStart.coerceAtLeast(0)), durationMs = dur, auto = false, always = false) else it
        }.sortedBy { it.atMs })
    }

    fun moveGraphicToPlayhead(id: String) {
        val src = _state.value.timeMap.toSource(editedPosition())
        edit { p -> p.copy(graphics = p.graphics.map { if (it.id == id) it.copy(atMs = src, auto = false, always = false) else it }.sortedBy { it.atMs }) }
    }

    // ------------------------------------------------------------ opening and ending screens

    fun selectCard(which: String?) {
        _state.value = _state.value.copy(selectedCard = which, selectedGroupId = null, selectedBRollId = null, selectedGraphicId = null, selectedClip = null, selectedCut = null)
    }

    private fun Project.card(which: String) = if (which == INTRO) intro else outro
    private fun Project.withCard(which: String, c: com.reelcap.app.data.TitleCard?) = if (which == INTRO) copy(intro = c) else copy(outro = c)

    /** The first line is the title, anything after it the small line under it. */
    fun setCardText(which: String, text: String) {
        val lines = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val title = lines.firstOrNull() ?: return
        edit { p -> p.card(which)?.let { p.withCard(which, it.copy(title = title, sub = lines.drop(1).joinToString(" ")).clamped()) } ?: p }
        showCard(which)
    }

    fun setCardLength(which: String, ms: Long) {
        edit { p -> p.card(which)?.let { p.withCard(which, it.copy(durationMs = ms).clamped()) } ?: p }
        showCard(which)
    }

    /** Background colour of a screen (null: the built-in one); the words switch to suit it. */
    fun setCardColor(which: String, bg: Int?) {
        edit { p -> p.card(which)?.let { p.withCard(which, it.copy(bg = bg, ink = null)) } ?: p }
        showCard(which)
    }

    fun removeCard(which: String) {
        edit { p -> p.withCard(which, null) }
        selectCard(null)
        com.reelcap.app.analytics.Analytics.event("card_removed", which)
    }

    /** Plays the screen from its start so a change can be seen. */
    fun showCard(which: String) {
        val map = _state.value.timeMap
        playFrom(if (which == INTRO) 0 else map.videoEndMs)
    }

    fun removeGraphic(id: String) {
        edit { p -> p.copy(graphics = p.graphics.filterNot { it.id == id }) }
        if (_state.value.selectedGraphicId == id) selectGraphic(null)
    }

    fun previewGraphic(g: Graphic, intoMs: Long = 1300) {
        val map = _state.value.timeMap
        pause()
        seekEdited(map.toEdited(g.atMs) + intoMs)
    }

    // ------------------------------------------------------------ B-roll

    fun selectBRoll(id: String?) {
        _state.value = _state.value.copy(selectedBRollId = id, selectedGroupId = null, selectedGraphicId = null, selectedClip = null, selectedCard = null, selectedCut = null)
    }

    /** Imports a photo or clip and drops it in at the playhead (3 s, or the clip's length). */
    fun addBRoll(uri: android.net.Uri) {
        if (_state.value.importingBRoll) return
        _state.value = _state.value.copy(importingBRoll = true)
        viewModelScope.launch {
            try {
                val b = repo.importBRoll(id, uri)
                val s = _state.value
                val p = s.project ?: return@launch
                val at = editedPosition().coerceAtMost((s.timeMap.editedDurationMs - 500).coerceAtLeast(0))
                val dur = minOf(3000L, b.maxDurationMs, (s.timeMap.editedDurationMs - at).coerceAtLeast(500))
                val placed = b.copy(atMs = s.timeMap.toSource(at), durationMs = dur)
                apply(p.copy(broll = p.broll + placed))
                selectBRoll(placed.id)
                seekEdited(at + com.reelcap.app.data.BROLL_FADE_MS + 40) // past the fade-in so it's visible

            } catch (e: Exception) {
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add that file.")
            } finally {
                _state.value = _state.value.copy(importingBRoll = false)
            }
        }
    }

    /** Imports several photos/clips and places them on key moments automatically. */
    fun autoBRoll(uris: List<android.net.Uri>) {
        if (uris.isEmpty() || _state.value.importingBRoll) return
        _state.value = _state.value.copy(importingBRoll = true)
        viewModelScope.launch {
            try {
                val imported = uris.mapNotNull { u -> runCatching { repo.importBRoll(id, u) }.getOrNull() }
                val s = _state.value
                val p = s.project ?: return@launch
                val placed = com.reelcap.app.caption.BRollPlanner.plan(imported, p.groups, s.timeMap, s.brolls)
                when {
                    imported.isEmpty() -> _message.value = "Couldn't read those files."
                    placed.isEmpty() -> _message.value = "No free spots left. Remove some B-roll or use a longer video."
                    else -> {
                        apply(p.copy(broll = p.broll + placed))
                        val skipped = imported.size - placed.size
                        _message.value = "Added ${placed.size} B-roll" + if (skipped > 0) " · $skipped didn't fit" else ""
                    }
                }
            } catch (e: Exception) {
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add those files.")
            } finally {
                _state.value = _state.value.copy(importingBRoll = false)
            }
        }
    }

    /** Another photo or clip in the same place, with the same length, motion and transition. */
    fun replaceBRoll(bid: String, uri: Uri) {
        if (_state.value.importingBRoll) return
        _state.value = _state.value.copy(importingBRoll = true)
        viewModelScope.launch {
            try {
                val b = repo.importBRoll(id, uri)
                val p = _state.value.project ?: return@launch
                val old = p.broll.firstOrNull { it.id == bid } ?: return@launch
                val next = b.copy(atMs = old.atMs, durationMs = old.durationMs.coerceAtMost(b.maxDurationMs), motion = old.motion, transition = old.transition)
                apply(p.copy(broll = p.broll.map { if (it.id == bid) next else it }))
                selectBRoll(next.id)
            } catch (e: Exception) {
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add that file.")
            } finally {
                _state.value = _state.value.copy(importingBRoll = false)
            }
        }
    }

    /** Shows the same photo or clip once more, in the next free moment. */
    fun duplicateBRoll(bid: String) {
        val s = _state.value
        val r = s.brolls.firstOrNull { it.id == bid } ?: return
        val dur = r.endMs - r.startMs
        // Every place it could start: right after each piece of B-roll that isn't before this one.
        val start = s.brolls.filter { it.endMs >= r.endMs }.map { it.endMs }.sorted()
            .firstOrNull { at -> at + dur <= s.timeMap.videoEndMs && s.brolls.none { at < it.endMs && at + dur > it.startMs } }
        if (start == null) { _message.value = "No free spot after this one. Make some room first."; return }
        val copy = r.b.copy(id = UUID.randomUUID().toString(), atMs = s.timeMap.toSource(start), durationMs = dur)
        edit { it.copy(broll = it.broll + copy) }
        selectBRoll(copy.id)
        seekEdited(start + com.reelcap.app.data.BROLL_FADE_MS + 40)
        com.reelcap.app.analytics.Analytics.event("duplicate", "broll")
    }

    fun removeBRoll(bid: String) = edit { p -> p.copy(broll = p.broll.filterNot { it.id == bid }) }

    private inline fun editBRoll(bid: String, crossinline f: (BRoll, TimeMap) -> BRoll) = edit { p ->
        val map = _state.value.timeMap
        p.copy(broll = p.broll.map { if (it.id == bid) f(it, map) else it })
    }

    /** Timeline drag: new edited start/end. */
    fun retimeBRoll(bid: String, editedStart: Long, editedEnd: Long) = editBRoll(bid) { b, map ->
        val dur = (editedEnd - editedStart).coerceIn(300, b.maxDurationMs)
        b.copy(atMs = map.toSource(editedStart.coerceAtLeast(0)), durationMs = dur)
    }

    fun setBRollMotion(bid: String, m: com.reelcap.app.data.BRollMotion) = editBRoll(bid) { b, _ -> b.copy(motion = m) }
    fun setBRollTransition(bid: String, tr: com.reelcap.app.data.BRollTransition) = editBRoll(bid) { b, _ -> b.copy(transition = tr) }
    fun setBRollDuration(bid: String, ms: Long) = editBRoll(bid) { b, _ -> b.copy(durationMs = ms.coerceIn(300, b.maxDurationMs)) }

    fun setBRollClipStart(bid: String, ms: Long) = editBRoll(bid) { b, _ ->
        val start = ms.coerceIn(0, (b.mediaDurationMs - 300).coerceAtLeast(0))
        val nb = b.copy(clipStartMs = start)
        nb.copy(durationMs = nb.durationMs.coerceAtMost(nb.maxDurationMs))
    }

    fun moveBRollToPlayhead(bid: String) {
        val t = editedPosition()
        editBRoll(bid) { b, map -> b.copy(atMs = map.toSource(t)) }
    }

    /** Called every frame by the editor: keeps the B-roll player on the right clip and time. */
    fun syncBRoll(t: Long) {
        if (asleep) return
        val r = _state.value.brolls.activeAt(t)
        if (r == null || r.b.kind != BRollKind.VIDEO) {
            if (brollPlayer.isPlaying) brollPlayer.pause()
            return
        }
        val target = r.mediaTimeMs(t)
        if (brollLoaded != r.id) {
            brollLoaded = r.id
            brollPlayer.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(repo.brollFile(id, r.b))))
            brollPlayer.prepare()
            brollPlayer.seekTo(target)
        } else if (kotlin.math.abs(brollPlayer.currentPosition - target) > if (player.isPlaying) 250 else 40) {
            brollPlayer.seekTo(target)
        }
        if (player.isPlaying && !brollPlayer.isPlaying) brollPlayer.play()
        else if (!player.isPlaying && brollPlayer.isPlaying) brollPlayer.pause()
    }

    private val imageCache = HashMap<String, ImageBitmap>()

    /** Preview-sized photo for a B-roll, decoded once. */
    suspend fun brollImage(b: BRoll): ImageBitmap? {
        imageCache[b.id]?.let { return it }
        val img = withContext(Dispatchers.IO) { com.reelcap.app.data.BRollImages.decode(repo.brollFile(id, b), 1280)?.asImageBitmap() }
        if (img != null) imageCache[b.id] = img
        return img
    }

    private fun loadBRollThumbs(p: Project) {
        val missing = p.broll.filter { it.id !in _brollThumbs.value }
        if (missing.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = missing.mapNotNull { b ->
                android.graphics.BitmapFactory.decodeFile(repo.brollThumb(id, b).absolutePath)?.let { b.id to it.asImageBitmap() }
            }
            _brollThumbs.value = _brollThumbs.value + loaded
        }
    }
    fun setEffects(effects: Effects) = edit { it.copy(effects = effects) }

    // ------------------------------------------------------------ edit brief

    /** What a remove in the brief took away, so "Add back" can restore exactly that. */
    private val briefStash = mutableMapOf<BriefItem, Project>()
    private val _briefRemoved = MutableStateFlow<Set<BriefItem>>(emptySet())
    val briefRemoved: StateFlow<Set<BriefItem>> = _briefRemoved.asStateFlow()

    /** Whether the edit has this part right now. */
    private fun Project.has(item: BriefItem): Boolean = when (item) {
        BriefItem.PAUSES -> cutSilences
        BriefItem.FILLERS -> cutFillers
        BriefItem.VIRAL -> effects.viral
        BriefItem.TITLES -> graphics.any { it.isTitle }
        BriefItem.POPUPS -> graphics.any { it.isPopUp }
        BriefItem.SCENES -> graphics.any { it.isScene }
        BriefItem.TEXT -> graphics.any { it.type == GraphicType.TEXT }
        BriefItem.ZOOMS -> zooms.isNotEmpty()
        BriefItem.EMOJI -> effects.emojiPops
        BriefItem.BROLL -> broll.isNotEmpty()
        BriefItem.COLOR -> !grade.isIdentity
        BriefItem.HOOK -> effects.hookText.isNotEmpty()
        BriefItem.FOLLOW -> effects.follow
    }

    /** Takes one part of the automatic edit out, from the brief. */
    fun briefRemove(item: BriefItem) {
        val p = _state.value.project ?: return
        briefStash[item] = p
        edit {
            when (item) {
                BriefItem.PAUSES -> it.cuttingPauses(false)
                BriefItem.FILLERS -> it.copy(cutFillers = false).withDerived()
                BriefItem.VIRAL -> it.copy(effects = it.effects.copy(viral = false))
                BriefItem.TITLES -> it.copy(graphics = it.graphics.filterNot { g -> g.isTitle })
                BriefItem.POPUPS -> it.copy(graphics = it.graphics.filterNot { g -> g.isPopUp })
                BriefItem.SCENES -> it.copy(graphics = it.graphics.filterNot { g -> g.isScene })
                BriefItem.TEXT -> it.copy(graphics = it.graphics.filter { g -> g.type != GraphicType.TEXT })
                BriefItem.ZOOMS -> it.copy(zooms = emptyList())
                BriefItem.EMOJI -> it.copy(effects = it.effects.copy(emojiPops = false))
                BriefItem.BROLL -> it.copy(broll = emptyList())
                BriefItem.COLOR -> it.copy(grade = com.reelcap.app.data.ColorGrade())
                BriefItem.HOOK -> it.copy(effects = it.effects.copy(hookText = ""))
                BriefItem.FOLLOW -> it.copy(effects = it.effects.copy(follow = false))
            }
        }
        _briefRemoved.value = _briefRemoved.value + item
        com.reelcap.app.analytics.Analytics.event("brief_remove", item.name)
    }

    /** Puts back what [briefRemove] took out. */
    fun briefRestore(item: BriefItem) {
        val before = briefStash.remove(item) ?: return
        edit {
            when (item) {
                BriefItem.PAUSES -> it.copy(cutSilences = before.cutSilences).withDerived()
                BriefItem.FILLERS -> it.copy(cutFillers = before.cutFillers).withDerived()
                BriefItem.VIRAL -> it.copy(effects = it.effects.copy(viral = before.effects.viral))
                BriefItem.TITLES -> it.copy(graphics = (before.graphics.filter { g -> g.isTitle } + it.graphics.filterNot { g -> g.isTitle }).sortedBy { g -> g.atMs })
                BriefItem.POPUPS -> it.copy(graphics = (before.graphics.filter { g -> g.isPopUp } + it.graphics.filterNot { g -> g.isPopUp }).sortedBy { g -> g.atMs })
                BriefItem.SCENES -> it.copy(graphics = (it.graphics.filterNot { g -> g.isScene } + before.graphics.filter { g -> g.isScene }).sortedBy { g -> g.atMs })
                BriefItem.TEXT -> it.copy(graphics = (it.graphics.filter { g -> g.type != GraphicType.TEXT } + before.graphics.filter { g -> g.type == GraphicType.TEXT }).sortedBy { g -> g.atMs })
                BriefItem.ZOOMS -> it.copy(zooms = before.zooms)
                BriefItem.EMOJI -> it.copy(effects = it.effects.copy(emojiPops = before.effects.emojiPops))
                BriefItem.BROLL -> it.copy(broll = before.broll)
                BriefItem.COLOR -> it.copy(grade = before.grade)
                BriefItem.HOOK -> it.copy(effects = it.effects.copy(hookText = before.effects.hookText))
                BriefItem.FOLLOW -> it.copy(effects = it.effects.copy(follow = before.effects.follow))
            }
        }
        _briefRemoved.value = _briefRemoved.value - item
        com.reelcap.app.analytics.Analytics.event("brief_add_back", item.name)
    }

    /** Simple editor: only the main tools in the toolbar. */
    val simpleEditor: StateFlow<Boolean> = settings.settings
        .map { it.simpleEditor }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, settings.settings.value.simpleEditor)

    fun setSimpleEditor(on: Boolean) {
        viewModelScope.launch { settings.setSimpleEditor(on) }
        com.reelcap.app.analytics.Analytics.event("simple_editor", if (on) "on" else "off")
    }

    /** Marks the brief as seen for this project, so it only opens by itself once. */
    fun markBriefSeen() {
        val p = _state.value.project ?: return
        if (!p.briefSeen) apply(p.copy(briefSeen = true), pushHistory = false)
    }

    /** Progress of finding the speaker for camera follow (0..1), or null when not running. */
    private val _followProgress = MutableStateFlow<Float?>(null)
    val followProgress: StateFlow<Float?> = _followProgress.asStateFlow()
    private var followJob: kotlinx.coroutines.Job? = null

    /** Turns camera follow on or off; the first time, finds the speaker through the video. */
    fun setFollow(on: Boolean) {
        edit { it.copy(effects = it.effects.copy(follow = on)) }
        val p = _state.value.project ?: return
        if (!on) { followJob?.cancel(); _followProgress.value = null; return }
        if (p.track != null) {
            if (com.reelcap.app.caption.followPathFor(p) == null) _message.value = "The speaker stays in place, so there's nothing to follow in this video."
            return
        }
        if (followJob?.isActive == true) return
        _followProgress.value = 0f
        com.reelcap.app.analytics.Analytics.event("follow", "on")
        followJob = viewModelScope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                val track = com.reelcap.app.render.SubjectTracker.track(
                    previewCopy.best(p), p.durationMs, p.displayWidth, p.displayHeight,
                ) { f -> _followProgress.value = f }
                apply(_state.value.project?.copy(track = track) ?: return@launch, pushHistory = false)
                com.reelcap.app.analytics.Analytics.timing("Camera follow", android.os.SystemClock.elapsedRealtime() - t0)
                android.util.Log.i("EdioFollow", "found ${track.x.count { it >= 0f }}/${track.x.size} zoom=${_state.value.project?.let { com.reelcap.app.caption.followPathFor(it)?.zoom }}")
                val now = _state.value.project
                if (now != null && com.reelcap.app.caption.followPathFor(now) == null) {
                    _message.value = if (track.x.count { it >= 0f } < track.x.size * com.reelcap.app.caption.FollowPath.MIN_FOUND)
                        "Couldn't find a face to follow in this video." else "The speaker stays in place, so there's nothing to follow in this video."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't run camera follow on this video.")
                edit { it.copy(effects = it.effects.copy(follow = false)) }
            } finally {
                _followProgress.value = null
            }
        }
    }

    fun setGrade(grade: com.reelcap.app.data.ColorGrade) = edit { it.copy(grade = grade) }

    /** Slider drags: show the change live, save it once on release through [setGrade]. */
    private val _liveGrade = MutableStateFlow<com.reelcap.app.data.ColorGrade?>(null)
    val liveGrade: StateFlow<com.reelcap.app.data.ColorGrade?> = _liveGrade
    fun previewGrade(grade: com.reelcap.app.data.ColorGrade?) { _liveGrade.value = grade }

    // ------------------------------------------------------------ pictures and logos

    private val _addingPicture = MutableStateFlow(false)
    /** One is being copied into the project. */
    val addingPicture: StateFlow<Boolean> = _addingPicture.asStateFlow()

    /** Pictures as they are drawn on the preview, by file. A null is one that couldn't be read. */
    private val pictures = HashMap<String, Bitmap?>()
    private val loadingPictures = HashSet<String>()
    /** Goes up as each one comes in; read while drawing, so the preview is drawn again. */
    private val picturesIn = androidx.compose.runtime.mutableIntStateOf(0)

    fun pictureFile(name: String): java.io.File = repo.pictureFile(id, name)

    fun pictureFor(g: Graphic): Bitmap? {
        if (picturesIn.intValue < 0) return null
        if (g.file in pictures) return pictures[g.file]
        if (loadingPictures.add(g.file)) viewModelScope.launch {
            pictures[g.file] = withContext(Dispatchers.IO) { com.reelcap.app.data.BRollImages.decode(repo.pictureFile(id, g.file), 1280) }
            picturesIn.intValue++
        }
        return null
    }

    /** What the person gave the project changed, not the video: nothing to undo. */
    private fun keepPictures(list: List<com.reelcap.app.data.Picture>) {
        val next = (_state.value.project ?: return).copy(pictures = list)
        _state.value = _state.value.copy(project = next)
        scheduleSave(next)
    }

    /** Copies a picked picture into the project; its number, or null when that didn't work. */
    private suspend fun takePicture(uri: android.net.Uri): Int? {
        // While a clip is being added the project is about to be replaced.
        addJob?.join()
        _addingPicture.value = true
        return try {
            val pic = repo.importPicture(id, uri)
            keepPictures((_state.value.project ?: return null).pictures + pic)
            _state.value.project?.pictures?.size
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _message.value = com.reelcap.app.data.UserErrors.message(e, "Couldn't add that picture.")
            null
        } finally {
            _addingPicture.value = false
        }
    }

    /** A picked picture on the video: a logo in the corner for good, a photo at the playhead. */
    fun addPicture(uri: android.net.Uri) {
        viewModelScope.launch {
            val n = takePicture(uri) ?: return@launch
            _state.value.project?.pictures?.getOrNull(n - 1)?.let { placePicture(it) }
        }
    }

    fun placePicture(pic: com.reelcap.app.data.Picture) {
        val p = _state.value.project ?: return
        val map = _state.value.timeMap
        val aspect = CaptionTimeline.aspect(p)
        val at = editedPosition().coerceIn(map.leadMs, (map.videoEndMs - 700).coerceAtLeast(map.leadMs))
        val g = if (pic.seeThrough) com.reelcap.app.data.Pictures.layer(pic, aspect, always = true, place = com.reelcap.app.caption.PictureSpot.corner(p), scale = com.reelcap.app.data.Pictures.SIZES.getValue("s"))
        else com.reelcap.app.caption.PictureSpot.clear(com.reelcap.app.data.Pictures.layer(pic, aspect, map.toSource(at), place = "middle", scale = com.reelcap.app.data.Pictures.SIZES.getValue("l")), p)
        edit { it.copy(graphics = (it.graphics + g).sortedBy { x -> x.atMs }) }
        selectGraphic(g.id)
        if (!g.always) { pause(); seekEdited(map.toEdited(g.atMs) + 700) }
        com.reelcap.app.analytics.Analytics.event("picture_added", if (g.always) "logo" else "photo")
    }

    /** On the whole time, or for a moment from the playhead on. */
    fun setPictureAlways(id: String, on: Boolean) {
        val map = _state.value.timeMap
        val at = map.toSource(editedPosition().coerceIn(map.leadMs, (map.videoEndMs - 700).coerceAtLeast(map.leadMs)))
        edit { p -> p.copy(graphics = p.graphics.map { if (it.id != id) it else if (on) it.copy(always = true) else it.copy(always = false, atMs = at, durationMs = com.reelcap.app.data.Pictures.SHOW_MS) }.sortedBy { it.atMs }) }
    }

    fun setPictureLook(id: String, design: Int) = updateGraphic(id) { g ->
        if (design == com.reelcap.app.data.PICTURE_FULL) g.copy(design = design, x = -1f, y = -1f, scale = 1f, rotation = 0f)
        else if (g.fillsFrame) g.copy(design = design, x = 0.5f, y = 0.44f, scale = com.reelcap.app.data.Pictures.SIZES.getValue("l")) else g.copy(design = design)
    }

    /** A picked picture behind the person, in [backdropFor]. */
    fun setBackdropPicture(uri: android.net.Uri) {
        val part = backdropFor
        viewModelScope.launch {
            val n = takePicture(uri) ?: return@launch
            _state.value.project?.pictures?.getOrNull(n - 1)?.let { setBackdrop(com.reelcap.app.data.Backdrop(com.reelcap.app.data.BackdropKind.PICTURE, file = it.file), part) }
        }
    }

    // ------------------------------------------------------------ background

    /** How far the new background is, or why it couldn't be made. Null when there is nothing to say. */
    val backdropNow: StateFlow<com.reelcap.app.render.Backdrops.Now?> =
        backdrops.now.map { it[id] }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, null)

    /** The part of the edited video (ms) the Background tool is working on; null is all of it. */
    var backdropFor: LongRange? = null

    /** Puts [b] behind the person in all of the video, or between two times of the edited one. */
    fun setBackdrop(b: com.reelcap.app.data.Backdrop?, part: LongRange? = null) {
        val p = _state.value.project ?: return
        val next = if (part == null) p.withBackdrop(b) else _state.value.timeMap.sourceRanges(part.first, part.last).fold(p) { a, r -> a.withBackdrop(b, r) }
        if (next == p) return
        apply(next)
        com.reelcap.app.analytics.Analytics.event("background", (b?.kind?.name?.lowercase() ?: "original") + if (part != null) " part" else "")
    }

    /** Gives a part with a background of its own other ends, in ms of the edited video. */
    fun moveBackdropPart(old: com.reelcap.app.data.BackdropPart, part: LongRange) {
        val p = _state.value.project ?: return
        val without = p.copy(backdropParts = p.backdropParts - old)
        val next = _state.value.timeMap.sourceRanges(part.first, part.last).fold(without) { a, r -> a.withBackdrop(old.backdrop, r) }
        if (next != p) apply(next)
    }

    fun removeBackdropPart(old: com.reelcap.app.data.BackdropPart) {
        val p = _state.value.project ?: return
        apply(p.copy(backdropParts = p.backdropParts - old))
    }

    /** The speaker cut out, for scenes they stand in front of. */
    val cutouts = com.reelcap.app.render.CutoutPreview()

    private fun useCutouts(p: Project) = cutouts.use(if (p.graphics.any { com.reelcap.app.caption.Scenes.inFront(it) }) repo.cutouts(id) else emptyList())

    /** The speaker cut out and in front of scene [id], or not. */
    fun setSceneFront(id: String, on: Boolean) {
        updateGraphic(id) { com.reelcap.app.caption.Scenes.withFront(it, on) }
        com.reelcap.app.analytics.Analytics.event("scene_front", if (on) "on" else "off")
    }

    fun retryBackdrop() { _state.value.project?.let(backdrops::retry) }

    private var filmstripJob: Job? = null

    /** The background asked for changed: one that was made before is there at once, another one is made now. */
    private fun followBackdrop(p: Project) {
        backdrops.follow(p)
        if (backdrops.hasRoom(p)) showVideoOf(p)
    }

    /** A new background is in the video: it takes over right away, also while playing. */
    private fun useBackdrop() {
        val p = _state.value.project ?: return
        useCutouts(p)
        val file = repo.backdropFile(p) ?: return
        if (file.length() == 0L || playlistKey?.first == previewCopy.best(p)) return
        updatePlaylist(p, editedPosition())
        syncClip()
        showVideoOf(p)
    }

    private fun showVideoOf(p: Project) {
        previewCopy.start(p)
        filmstripJob?.cancel()
        filmstripJob = viewModelScope.launch(Dispatchers.IO) { loadFilmstrip(p) }
    }

    /** Phone tests: what the picture tools and the chat's picture button do, without the gallery (see DebugNav.picture). */
    fun debugPicture(spec: String) {
        val what = spec.substringBefore(' ')
        // "blur@2000-6000": only that part.
        val at = spec.substringAfter('@', "").split('-').mapNotNull { it.trim().toLongOrNull() }.takeIf { it.size == 2 }?.let { it[0]..it[1] }
        if (what == "front") { _state.value.project?.graphics?.filter { it.isScene }?.forEach { setSceneFront(it.id, spec != "front off") }; return }
        val uri = spec.substringBefore('@').substringAfter(' ', "").takeIf { it.isNotEmpty() }?.let(android.net.Uri::parse)
        if (uri == null) {
            setBackdrop(
                when (what.substringBefore('@')) {
                    "original" -> null
                    "studio" -> com.reelcap.app.data.Backdrop()
                    "blur" -> com.reelcap.app.data.Backdrop(com.reelcap.app.data.BackdropKind.BLUR)
                    else -> com.reelcap.app.data.Backdrop(com.reelcap.app.data.BackdropKind.COLOR, com.reelcap.app.data.CardColors.parse(what.substringBefore('@')) ?: return)
                },
                at,
            )
        } else when (what) {
            "add" -> addPicture(uri)
            "back" -> { backdropFor = at; setBackdropPicture(uri); backdropFor = null }
            "attach" -> attachPictures(listOf(uri))
            "give" -> chat.value.lastOrNull { it.needs.isNotEmpty() }?.let { giveChatPicture(it.id, uri) }
        }
    }

    // ------------------------------------------------------------ filmstrip

    private fun loadFilmstrip(p: Project) {
        val file = previewCopy.best(p)
        if (!file.exists() || p.durationMs <= 0) return
        val count = (p.durationMs / 1500).toInt().coerceIn(6, 48)
        var r: com.reelcap.app.render.VideoFrames? = null
        try {
            r = com.reelcap.app.render.VideoFrames(file)
            val frames = mutableListOf<Pair<Long, ImageBitmap>>()
            for (i in 0 until count) {
                val t = p.durationMs * i / count
                val bmp = r.at(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 170)?.let {
                    if (it.width <= 200) it else Bitmap.createScaledBitmap(it, 96, (96f * it.height / it.width).toInt().coerceAtLeast(1), true)
                }
                if (bmp != null) {
                    frames += t to bmp.asImageBitmap()
                    if (i % 6 == 5) _filmstrip.value = frames.toList()
                }
            }
            _filmstrip.value = frames
        } catch (_: Exception) {
        } finally {
            r?.close()
        }
    }

    override fun onCleared() {
        val last = _state.value.project
        val pending = last?.takeIf { saveJob?.isActive == true }
        // The last save first, then chat answers may go straight into the saved project again.
        appScope.launch {
            if (pending != null) repo.save(pending)
            chatStore.detach(id)
            // With the editor closed there is no undo to go back to the other backgrounds.
            last?.let { withContext(Dispatchers.IO) { backdrops.tidy(it) } }
        }
        cutouts.close()
        runCatching { booster?.release() }
        asleep = true
        player.release()
        brollPlayer.release()
        if (soundIds.isNotEmpty()) soundPool.release()
        super.onCleared()
    }
}

/** Pictures one chat message can carry. */
const val MAX_ATTACHED = 3

const val INTRO = "intro"
const val OUTRO = "outro"
