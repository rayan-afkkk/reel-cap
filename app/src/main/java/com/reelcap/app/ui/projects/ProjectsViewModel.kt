package com.reelcap.app.ui.projects

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Status
import com.reelcap.app.work.ProcessingWorker
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class ProjectFilter(val label: String) { All("All"), Drafts("Drafts"), Exported("Exported") }

data class ProjectsUiState(
    val loading: Boolean = true,
    val all: List<Project> = emptyList(),
    val visible: List<Project> = emptyList(),
    val filter: ProjectFilter = ProjectFilter.All,
    val query: String = "",
)

/** Shared by Home and Projects tabs. Deletion is deferred so it can be undone. */
@HiltViewModel
class ProjectsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    @com.reelcap.app.di.AppScope private val appScope: kotlinx.coroutines.CoroutineScope,
    settingsRepo: com.reelcap.app.data.SettingsRepository,
    private val freeQuota: com.reelcap.app.data.FreeQuota,
    val renderer: com.reelcap.app.caption.CaptionRenderer,
) : ViewModel() {
    val settings: StateFlow<com.reelcap.app.data.Settings> = settingsRepo.settings
    private val filter = MutableStateFlow(ProjectFilter.All)
    private val query = MutableStateFlow("")
    private val pendingDelete = MutableStateFlow<Set<String>>(emptySet())

    val state: StateFlow<ProjectsUiState> = combine(repo.projects, filter, query, pendingDelete) { list, f, q, pending ->
        val all = list.orEmpty().filterNot { it.id in pending }
        val visible = all.filter {
            when (f) {
                ProjectFilter.All -> true
                ProjectFilter.Drafts -> it.status == Status.DRAFT
                ProjectFilter.Exported -> it.status == Status.EXPORTED
            }
        }.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) || it.groups.any { g -> g.text.contains(q.trim(), true) } }
        ProjectsUiState(loading = list == null, all = all, visible = visible, filter = f, query = q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProjectsUiState())

    fun thumb(id: String): File = repo.thumbFile(id)
    fun setFilter(f: ProjectFilter) { filter.value = f }
    fun setQuery(q: String) { query.value = q }

    /** Hides the project now; call [commitDelete] after the undo window or [undoDelete]. False if it already is. */
    fun requestDelete(id: String): Boolean {
        if (id in pendingDelete.value) return false
        pendingDelete.update { it + id }
        return true
    }
    fun undoDelete(id: String) = pendingDelete.update { it - id }
    fun commitDelete(id: String) = viewModelScope.launch {
        remove(id)
        pendingDelete.update { it - id }
    }

    /** The undo window closes with the screen: what is still hidden is deleted for real. */
    fun commitPending() {
        val pending = pendingDelete.value
        if (pending.isEmpty()) return
        appScope.launch {
            pending.forEach { remove(it) }
            pendingDelete.update { it - pending }
        }
    }

    private suspend fun remove(id: String) {
        // A video stopped for its music, or one this phone can't read, never got captions, so it doesn't cost a free one.
        repo.load(id)?.let { if (it.neverMade) freeQuota.giveBack(it.createdAt) }
        stopWork(id)
        repo.delete(id)
    }

    private fun stopWork(id: String) = WorkManager.getInstance(context).run {
        cancelUniqueWork(ProcessingWorker.workName(id))
        cancelUniqueWork(com.reelcap.app.work.MusicRemovalWorker.workName(id))
    }

    fun rename(id: String, name: String) = viewModelScope.launch { repo.rename(id, name) }
    fun duplicate(id: String) = viewModelScope.launch { repo.duplicate(id) }

    fun retryIfFailed(project: Project) {
        if (project.stage == Stage.FAILED && !project.musicBlocked) {
            appScope.launch {
                repo.update(project.id) { it.copy(stage = Stage.PROCESSING, errorMessage = null) }
                ProcessingWorker.enqueue(context, project.id, restart = true)
            }
        }
    }

    override fun onCleared() {
        commitPending()
        super.onCleared()
    }
}
