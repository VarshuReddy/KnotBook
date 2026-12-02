package com.project.knotbook.di

import android.content.Context
import androidx.room.Room
import com.project.knotbook.KnotBookDatabase
import com.project.knotbook.dao.PendingProjectDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {


    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context
    ): KnotBookDatabase {
        return Room.databaseBuilder(context,
            KnotBookDatabase::class.java,"knotbook_databse").build()
    }

    @Provides
    fun providePendingProjectDao(
        database: KnotBookDatabase
    ): PendingProjectDao {
        return database.pendingProjectDao()
    }


}