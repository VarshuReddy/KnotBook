package com.project.knotbook

import androidx.room.Database
import androidx.room.RoomDatabase
import com.project.knotbook.dao.PendingProjectDao
import com.project.knotbook.model.PendingProjectEntity


@Database( entities = [PendingProjectEntity::class],
    version = 1,
    exportSchema = false)
abstract class KnotBookDatabase: RoomDatabase (){

    abstract fun pendingProjectDao(): PendingProjectDao

}