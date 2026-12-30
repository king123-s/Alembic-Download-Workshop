package com.example.downloadmanager.di

import android.content.Context
import androidx.room.Room
import com.example.downloadmanager.data.database.DownloadDao
import com.example.downloadmanager.data.database.DownloadDatabase
import com.example.downloadmanager.data.database.SegmentChunkDao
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
    fun provideDownloadDatabase(@ApplicationContext context: Context): DownloadDatabase =
        Room.databaseBuilder(context, DownloadDatabase::class.java, "download_manager.db")
            .addMigrations(
                DownloadDatabase.MIGRATION_1_2,
                DownloadDatabase.MIGRATION_2_3,
                DownloadDatabase.MIGRATION_3_4,
                DownloadDatabase.MIGRATION_4_5
            )
            .build()

    @Provides
    @Singleton
    fun provideDownloadDao(database: DownloadDatabase): DownloadDao = database.downloadDao()

    @Provides
    @Singleton
    fun provideSegmentChunkDao(database: DownloadDatabase): SegmentChunkDao = database.segmentChunkDao()
}
