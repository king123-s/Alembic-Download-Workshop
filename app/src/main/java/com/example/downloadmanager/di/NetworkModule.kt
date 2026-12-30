package com.example.downloadmanager.di

import com.example.downloadmanager.data.network.DownloadHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /** 全局唯一的 OkHttpClient（连接池 / 线程池复用） */
    @Provides
    @Singleton
    fun provideDownloadHttpClient(): DownloadHttpClient = DownloadHttpClient()
}
