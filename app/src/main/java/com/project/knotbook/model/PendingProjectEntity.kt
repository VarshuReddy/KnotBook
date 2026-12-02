package com.project.knotbook.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pending_projects")
data class PendingProjectEntity(
    @PrimaryKey(autoGenerate = true)
    val localId: Long = 0,

    @ColumnInfo(defaultValue = "''")
    val requestId: String = "",

    val title: String,
    val category: String?,
    val status: String,
    val requestJson: String,

    val syncStatus: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis()
)