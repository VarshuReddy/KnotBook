package com.project.knotbook.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.project.knotbook.model.PendingProjectEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingProjectDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(project: PendingProjectEntity): Long

    @Query("""
        SELECT * FROM pending_projects
        ORDER BY createdAt DESC
    """)
    fun getAllPendingProjects(): Flow<List<PendingProjectEntity>>

    @Query("""
        SELECT * FROM pending_projects
        WHERE syncStatus IN ('PENDING', 'SYNCING')
        ORDER BY createdAt ASC
    """)
    suspend fun getProjectsToSync(): List<PendingProjectEntity>

    @Query("""
        DELETE FROM pending_projects
        WHERE localId = :localId
    """)
    suspend fun delete(localId: Long)


    @Query("""
    UPDATE pending_projects
    SET syncStatus = :status
    WHERE localId = :localId
""")
    suspend fun updateSyncStatus(localId: Long, status: String)

    @Query("""
    UPDATE pending_projects
    SET requestId = :requestId
    WHERE localId = :localId
""")
    suspend fun updateRequestId(localId: Long, requestId: String)

    @Query("""
    UPDATE pending_projects
    SET syncStatus = 'PENDING'
    WHERE syncStatus = 'FAILED'
""")
    suspend fun resetFailedProjects()


    @Query("""
    UPDATE pending_projects
    SET syncStatus = 'PENDING'
    WHERE syncStatus = 'NEEDS_AUTH'
""")
    suspend fun resetAuthBlockedProjects()
}