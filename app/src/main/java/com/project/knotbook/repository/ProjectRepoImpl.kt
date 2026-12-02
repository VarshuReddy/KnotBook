package com.project.knotbook.repository

import com.google.gson.Gson
import com.project.knotbook.api.ProjectApi
import com.project.knotbook.dao.PendingProjectDao
import com.project.knotbook.model.AddTimeRequest
import com.project.knotbook.model.CreateProjectRequest
import com.project.knotbook.model.CreateProjectResult
import com.project.knotbook.model.PendingProjectEntity
import com.project.knotbook.model.ProjectDetailResponse
import com.project.knotbook.model.ProjectListResponse
import com.project.knotbook.model.ProjectNoteRequest
import com.project.knotbook.model.ProjectNoteResponse
import com.project.knotbook.model.ProjectPhotoResponse
import com.project.knotbook.utils.NetworkMonitor
import com.project.knotbook.utils.ProjectSyncScheduler
import jakarta.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID

class ProjectRepositoryImpl @Inject constructor(
    private val projectApi: ProjectApi,
    private val pendingProjectDao: PendingProjectDao,
    private val networkMonitor: NetworkMonitor,
    private val projectSyncScheduler: ProjectSyncScheduler
) : ProjectRepository {

    override suspend fun getProjects(
        page: Int,
        size: Int,
        search: String?,
        status: String?
    ): ProjectListResponse {
        return projectApi.getProjects(page, size, search, status)
    }

    override suspend fun createProject(
        request: CreateProjectRequest
    ): CreateProjectResult {

        val online = networkMonitor.isOnline.first()
        val id =  UUID.randomUUID().toString()
        if (!online) {
            return saveProjectLocally(request, id)
        }

        return try {
            val project = projectApi.createProject(
                requestId = id,
                request =request
            )

            CreateProjectResult.Created(project)

        } catch (e: IOException) {
            // Network disappeared while the request was being made.
            saveProjectLocally(request,id)
        }
    }

    private suspend fun saveProjectLocally(
        request: CreateProjectRequest,
        id: String
    ): CreateProjectResult.SavedOffline {

        val entity = PendingProjectEntity(
            title = request.title,
            category = request.category,
            status = request.status,
            requestJson = Gson(). toJson(request),
            requestId = id

        )

        val localId = pendingProjectDao.insert(entity)

        projectSyncScheduler.scheduleSync()

        return CreateProjectResult.SavedOffline(localId)
    }

    override suspend fun retryFailedProjects() {
        pendingProjectDao.resetFailedProjects()
        projectSyncScheduler.scheduleSync()
    }

    override suspend fun resumeProjectsAfterLogin() {
        pendingProjectDao.resetAuthBlockedProjects()
        projectSyncScheduler.scheduleSync()
    }

    override fun getPendingProjects(): Flow<List<PendingProjectEntity>> {
        return pendingProjectDao.getAllPendingProjects()
    }

    override suspend fun getProject(
        projectId: Long
    ): ProjectDetailResponse {
        return projectApi.getProject(projectId)
    }

    override suspend fun addProjectTime(
        projectId: Long,
        request: AddTimeRequest
    ) {
        projectApi.addProjectTime(projectId, request)
    }

    override suspend fun uploadPhoto(
        projectId: Long,
        file: MultipartBody.Part,
        caption: RequestBody?,
        isCover: RequestBody?,
        takenAt: RequestBody?
    ): ProjectPhotoResponse {
        return projectApi.uploadPhoto(
            projectId,
            file,
            caption,
            isCover,
            takenAt
        )
    }

    override suspend fun getProjectPhotos(
        projectId: Long
    ): List<ProjectPhotoResponse> {
        return projectApi.getProjectPhotos(projectId)
    }

    override suspend fun deletePhoto(
        projectId: Long,
        photoId: Long
    ) {
        projectApi.deletePhoto(projectId, photoId)
    }

    override suspend fun setCoverPhoto(
        projectId: Long,
        photoId: Long
    ) {
        projectApi.setCoverPhoto(projectId, photoId)
    }

    override suspend fun getProjectNotes(
        projectId: Long
    ): ProjectNoteResponse? {
        val response = projectApi.getProjectNotes(projectId)

        return when {
            response.isSuccessful -> response.body()
            response.code() == 404 -> null
            else -> throw HttpException(response)
        }
    }

    override suspend fun saveProjectNotes(
        projectId: Long,
        request: ProjectNoteRequest
    ): ProjectNoteResponse {
        return projectApi.saveProjectNotes(projectId, request)
    }

    override suspend fun deleteProject(projectId: Long): Result<Unit> {
        return try {
            val response = projectApi.deleteProject(projectId)

            if (response.isSuccessful) {
                Result.success(Unit)
            } else {
                Result.failure(
                    Exception("Failed to delete project: ${response.code()}")
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}