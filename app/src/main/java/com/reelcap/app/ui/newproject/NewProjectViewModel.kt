package com.reelcap.app.ui.newproject

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.data.FreeQuota
import com.reelcap.app.data.Language
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Templates
import com.reelcap.app.data.startStyle
import com.reelcap.app.data.withCaptionStyle
import com.reelcap.app.whisper.CaptionSetup
import com.reelcap.app.whisper.Captioner
import com.reelcap.app.whisper.ModelManager
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel
import com.reelcap.app.work.MusicRemovalWorker
import com.reelcap.app.work.ProcessingWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class NewProjectUiState(
    /** False until the projects have been read: nothing is known about this one yet. */
    val loaded: Boolean = false,
    val project: Project? = null,
    val step: Int = 0,
    val progress: Float = 0f,
    val status: String = "Preparing…",
    val running: Boolean = false,
    val model: WhisperModel = WhisperModel.BASE,
    val modelState: ModelState = ModelState.NotDownloaded,
    /** Whether [model] is the quality picked in Settings, not the one this language needs. */
    val modelPicked: Boolean = true,
    /** Music removal: running, with its progress, or the reason it stopped. */
    val removing: Boolean = false,
    val removeProgress: Float = 0f,
    val removeStatus: String = "",
    val removeError: String? = null,
) {
    val done: Boolean get() = project?.stage == Stage.READY
    val failed: Boolean get() = project?.stage == Stage.FAILED

    /** Deleted meanwhile (an old notification can still lead here). */
    val gone: Boolean get() = loaded && project == null
}

@HiltViewModel
class NewProjectViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedState: SavedStateHandle,
    private val repo: ProjectRepository,
    private val models: ModelManager,
    private val settings: SettingsRepository,
    private val freeQuota: FreeQuota,
    @com.reelcap.app.di.AppScope private val appScope: kotlinx.coroutines.CoroutineScope,
) : ViewModel() {
    val id: String = checkNotNull(savedState["id"])
    private val workManager = WorkManager.getInstance(context)
    private var discarded = false
    private val room = Captioner.hasRoom(context)

    val state: StateFlow<NewProjectUiState> = combine(
        repo.projects.map { list -> (list != null) to list?.firstOrNull { it.id == id } },
        workManager.getWorkInfosForUniqueWorkFlow(ProcessingWorker.workName(id)),
        settings.settings,
        models.states,
        workManager.getWorkInfosForUniqueWorkFlow(MusicRemovalWorker.workName(id)),
    ) { (loaded, project), infos, s, modelStates, removals ->
        val info = infos.firstOrNull()
        val removal = removals.firstOrNull()
        // After the music is out the project moves on to captions; a finished removal must not hide that.
        val removing = removal?.state == WorkInfo.State.RUNNING || removal?.state == WorkInfo.State.ENQUEUED || removal?.state == WorkInfo.State.BLOCKED
        val running = info?.state == WorkInfo.State.RUNNING || info?.state == WorkInfo.State.ENQUEUED
        val step = info?.progress?.getInt(ProcessingWorker.KEY_STEP, 0) ?: 0
        val progress = info?.progress?.getFloat(ProcessingWorker.KEY_PROGRESS, 0f) ?: 0f
        val status = info?.progress?.getString(ProcessingWorker.KEY_STATUS)
        val setup = CaptionSetup.of(project?.language ?: Language.AUTO, s.model, modelStates, room)
        NewProjectUiState(
            loaded = loaded,
            project = project,
            step = if (project?.stage == Stage.READY) 4 else step,
            progress = if (project?.stage == Stage.READY) 1f else progress,
            status = when {
                project?.stage == Stage.READY -> "Your reel is ready"
                project?.stage == Stage.FAILED -> "Something went wrong"
                status != null -> status
                else -> "Preparing…"
            },
            running = running,
            model = setup.model,
            modelState = setup.state,
            modelPicked = setup.model == s.model,
            removing = removing,
            removeProgress = removal?.progress?.getFloat(MusicRemovalWorker.KEY_PROGRESS, 0f) ?: 0f,
            removeStatus = removal?.progress?.getString(MusicRemovalWorker.KEY_STATUS) ?: "Getting ready",
            removeError = if (removal?.state == WorkInfo.State.FAILED && project?.musicBlocked == true) {
                removal.outputData.getString(MusicRemovalWorker.KEY_ERROR) ?: "Couldn't remove the music."
            } else null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NewProjectUiState())

    init {
        // Re-attach processing if the app was killed mid-way.
        viewModelScope.launch {
            val p = repo.load(id) ?: return@launch
            if (p.stage == Stage.IMPORTING || p.stage == Stage.PROCESSING) ProcessingWorker.enqueue(context, id)
        }
    }

    fun thumb(): File = repo.thumbFile(id)

    /**
     * Captions again after a choice changed. While the music is still in (or being taken out) there is nothing
     * to caption yet: the choice is saved, and captioning starts with it once the music is gone.
     */
    private fun restartWithChoice(p: Project) {
        if (p.musicBlocked || state.value.removing) return
        restartTranscription()
    }

    private fun restartTranscription() {
        // Saved first, then started: the other way round, the worker's own save could be overwritten.
        appScope.launch {
            repo.update(id) { it.copy(stage = Stage.PROCESSING, errorMessage = null) }
            ProcessingWorker.enqueue(context, id, restart = true)
        }
    }

    fun setLanguage(language: Language) = viewModelScope.launch {
        val p = repo.load(id) ?: return@launch
        if (p.language == language) return@launch
        repo.update(id) { it.copy(language = language) }
        restartWithChoice(p)
    }

    fun setScript(script: ScriptMode) = viewModelScope.launch {
        val p = repo.load(id) ?: return@launch
        if (p.script == script) return@launch
        repo.update(id) { it.copy(script = script) }
        restartWithChoice(p)
    }

    fun setEditStyle(style: com.reelcap.app.data.EditStyle) = viewModelScope.launch {
        repo.update(id) { if (it.startStyle == style) it else com.reelcap.app.data.EditStyles.start(it, style) }
        com.reelcap.app.analytics.Analytics.event("edit_style", style.name.lowercase())
    }

    fun setTemplate(templateId: String) = viewModelScope.launch {
        val t = Templates.byId(templateId) ?: return@launch
        repo.update(id) { it.withCaptionStyle(t.style) }
    }

    fun setCutSilences(on: Boolean) = viewModelScope.launch { repo.update(id) { it.copy(cutSilences = on).withDerived() } }

    fun setAutoZoom(on: Boolean) = viewModelScope.launch {
        repo.update(id) { p ->
            val zooms = if (on) (p.zooms.filterNot { it.auto } + EmphasisDetector.autoZooms(p.groups, p.titlesOn)) else p.zooms.filterNot { it.auto }
            p.copy(autoZoom = on, zooms = zooms)
        }
    }

    fun selectModel(m: WhisperModel) = viewModelScope.launch {
        settings.setModel(m)
        // The worker waits for the model chosen when it started; restart so it uses the new one.
        if (!state.value.done) repo.load(id)?.let { restartWithChoice(it) }
    }
    fun downloadModel() = models.download(state.value.model)
    fun retry() = restartTranscription()

    /** Takes the music out (keeps the voice), then captions the video as usual. */
    fun removeMusic() {
        com.reelcap.app.analytics.Analytics.event("music_remove_tapped")
        MusicRemovalWorker.enqueue(context, id)
    }

    /** Throws this project away (a video Edio can't edit). It never got captions, so it doesn't cost a free video. */
    fun discard() {
        if (discarded) return
        discarded = true
        state.value.project?.let { if (it.musicBlocked || it.neverMade) freeQuota.giveBack(it.createdAt) }
        workManager.cancelUniqueWork(ProcessingWorker.workName(id))
        workManager.cancelUniqueWork(MusicRemovalWorker.workName(id))
        appScope.launch { repo.delete(id) }
    }
}
