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

    @Query("SELECT * FROM pending_projects ORDER BY createdAt DESC")
    fun getAllPendingProjects(): Flow<List<PendingProjectEntity>>

    @Query("SELECT * FROM pending_projects WHERE syncStatus = 'PENDING'")
    suspend fun getProjectsToSync(): List<PendingProjectEntity>

    @Query("DELETE FROM pending_projects WHERE localId = :localId")
    suspend fun delete(localId: Long)
}