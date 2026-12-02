package com.project.knotbook.utils

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.project.knotbook.api.ProjectApi
import com.project.knotbook.dao.PendingProjectDao
import com.project.knotbook.model.CreateProjectRequest
import com.project.knotbook.model.RefreshResult
import com.project.knotbook.repository.AuthRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

@HiltWorker
class ProjectSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pendingProjectDao: PendingProjectDao,
    private val projectApi: ProjectApi,
    private val authRepository: AuthRepository
) : CoroutineWorker(context, params) {

    private val gson = Gson()

    override suspend fun doWork(): Result {

        val pendingProjects = pendingProjectDao.getProjectsToSync()

        if (pendingProjects.isEmpty()) {
            return Result.success()
        }

        for (project in pendingProjects) {

            try {
                // 1. Ensure the project has a persistent request ID.
                val requestId = project.requestId.ifBlank {
                    UUID.randomUUID().toString().also {
                        pendingProjectDao.updateRequestId(project.localId, it)
                    }
                }

                // 2. Rebuild the original API request.
                val request = gson.fromJson(
                    project.requestJson,
                    CreateProjectRequest::class.java
                ) ?: throw IllegalArgumentException("Invalid saved project request")

                pendingProjectDao.updateSyncStatus(project.localId, "SYNCING")

                // 3. First upload attempt.
                try {
                    projectApi.createProject(requestId, request)
                    pendingProjectDao.delete(project.localId)

                } catch (e: HttpException) {

                    if (e.code() == 401) {
                        // Access token may have expired.
                        when (authRepository.refreshSession()) {

                            RefreshResult.Success -> {
                                // Retry with exactly the same request ID and body.
                                try {
                                    projectApi.createProject(requestId, request)
                                    pendingProjectDao.delete(project.localId)

                                } catch (retryError: CancellationException) {
                                    throw retryError

                                } catch (retryError: IOException) {
                                    pendingProjectDao.updateSyncStatus(
                                        project.localId, "PENDING"
                                    )
                                    return Result.retry()

                                } catch (retryError: HttpException) {
                                    when {
                                        retryError.code() == 401 -> {
                                            pendingProjectDao.updateSyncStatus(
                                                project.localId, "NEEDS_AUTH"
                                            )
                                            return Result.failure()
                                        }

                                        isTemporaryHttpError(retryError.code()) -> {
                                            pendingProjectDao.updateSyncStatus(
                                                project.localId, "PENDING"
                                            )
                                            return Result.retry()
                                        }

                                        else -> {
                                            pendingProjectDao.updateSyncStatus(
                                                project.localId, "FAILED"
                                            )
                                        }
                                    }

                                } catch (retryError: Exception) {
                                    pendingProjectDao.updateSyncStatus(
                                        project.localId, "FAILED"
                                    )
                                }
                            }

                            RefreshResult.InvalidToken -> {
                                pendingProjectDao.updateSyncStatus(
                                    project.localId, "NEEDS_AUTH"
                                )
                                return Result.failure()
                            }

                            RefreshResult.Retry -> {
                                pendingProjectDao.updateSyncStatus(
                                    project.localId, "PENDING"
                                )
                                return Result.retry()
                            }
                        }

                    } else if (isTemporaryHttpError(e.code())) {
                        pendingProjectDao.updateSyncStatus(
                            project.localId, "PENDING"
                        )
                        return Result.retry()

                    } else {
                        // Permanent error, such as invalid project data.
                        pendingProjectDao.updateSyncStatus(
                            project.localId, "FAILED"
                        )
                    }

                } catch (e: IOException) {
                    pendingProjectDao.updateSyncStatus(
                        project.localId, "PENDING"
                    )
                    return Result.retry()
                }

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {
                // Invalid saved JSON or another unexpected project-level error.
                pendingProjectDao.updateSyncStatus(
                    project.localId, "FAILED"
                )
            }
        }

        return Result.success()
    }

    private fun isTemporaryHttpError(code: Int): Boolean {
        return code == 408 || code == 429 || code in 500..599
    }
}