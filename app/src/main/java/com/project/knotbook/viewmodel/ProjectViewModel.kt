package com.project.knotbook.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.project.knotbook.model.PendingProjectEntity
import com.project.knotbook.model.ProjectListItemResponse
import com.project.knotbook.repository.ProjectRepository
import com.project.knotbook.utils.NetworkMonitor
import com.project.knotbook.utils.ProjectSyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState

    data class Success(
        val projects: List<ProjectListItemResponse>
    ) : ProjectsUiState

    data class Error(val message: String) : ProjectsUiState
}

@HiltViewModel
class ProjectViewModel @Inject constructor(
    private val repository: ProjectRepository,
    networkMonitor: NetworkMonitor,
    private val syncScheduler: ProjectSyncScheduler
) : ViewModel() {

    private val _uiState =
        MutableStateFlow<ProjectsUiState>(ProjectsUiState.Loading)

    val uiState = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _selectedStatus = MutableStateFlow<String?>(null)
    val selectedStatus = _selectedStatus.asStateFlow()

    val isOnline = networkMonitor.isOnline.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false
    )

    private var searchJob: Job? = null



    init {
        viewModelScope.launch {
            isOnline.collect {
                loadProjects()
            }
        }

        // Observe WorkManager synchronization.
        viewModelScope.launch {
            syncScheduler.observeSyncWork().collect { workInfos ->

                val allFinished =
                    workInfos.isNotEmpty() &&
                            workInfos.all { it.state.isFinished }

                if (allFinished) {
                    loadProjects()
                }
            }
        }
    }

    fun onSearchChange(query: String) {
        _searchQuery.value = query

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350.milliseconds)
            loadProjects()
        }
    }

    fun onStatusChange(status: String?) {
        _selectedStatus.value = status
        loadProjects()
    }

    fun loadProjects() {
        viewModelScope.launch {
            _uiState.value = ProjectsUiState.Loading

            try {
                val pending = repository.getPendingProjects().first()

                val serverProjects = if (isOnline.value) {
                    repository.getProjects(
                        page = 0,
                        size = 50,
                        search = _searchQuery.value.trim()
                            .takeIf { it.isNotEmpty() },
                        status = _selectedStatus.value
                    ).content
                } else {
                    emptyList()
                }

                val query = _searchQuery.value.trim()

                val pendingItems = pending
                    .filter { project ->
                        (query.isEmpty() ||
                                project.title.contains(query, ignoreCase = true)) &&
                                (_selectedStatus.value == null ||
                                        project.status == _selectedStatus.value)
                    }
                    .map { project ->
                        project.toProjectListItem()
                    }

                // Pending projects appear first, followed by server projects.
                _uiState.value = ProjectsUiState.Success(
                    projects = pendingItems + serverProjects
                )

            } catch (e: Exception) {
                // If the API fails, still show locally saved projects.
                try {
                    val pending = repository.getPendingProjects().first()

                    val query = _searchQuery.value.trim()

                    val pendingItems = pending
                        .filter { project ->
                            (query.isEmpty() ||
                                    project.title.contains(query, ignoreCase = true)) &&
                                    (_selectedStatus.value == null ||
                                            project.status == _selectedStatus.value)
                        }
                        .map { it.toProjectListItem() }

                    if (pendingItems.isNotEmpty()) {
                        _uiState.value =
                            ProjectsUiState.Success(pendingItems)
                    } else {
                        _uiState.value = ProjectsUiState.Error(
                            if (!isOnline.value) {
                                "You're offline. Connect to the internet to load your projects."
                            } else {
                                e.message ?: "Unable to load projects"
                            }
                        )
                    }
                } catch (localError: Exception) {
                    _uiState.value = ProjectsUiState.Error(
                        localError.message ?: "Unable to load projects"
                    )
                }
            }
        }
    }

    private fun PendingProjectEntity.toProjectListItem() =
        ProjectListItemResponse(
            id = -localId,
            title = title,
            category = category,
            status = status,
            coverImageUrl = null,
            startDate = null,
            totalTimeMinutes = 0L,
            isPendingSync = true,
            syncStatus = syncStatus
        )

    fun retryFailedProjects() {
        viewModelScope.launch {
            repository.retryFailedProjects()
        }
    }
}