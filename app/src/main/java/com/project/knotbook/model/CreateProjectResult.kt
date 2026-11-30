package com.project.knotbook.model

sealed interface CreateProjectResult {

    data class Created(
        val project: ProjectDetailResponse
    ) : CreateProjectResult

    data class SavedOffline(
        val localId: Long
    ) : CreateProjectResult
}