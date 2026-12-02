package com.project.knotbook.model

sealed interface RefreshResult {
    data object Success : RefreshResult
    data object InvalidToken : RefreshResult
    data object Retry : RefreshResult
}