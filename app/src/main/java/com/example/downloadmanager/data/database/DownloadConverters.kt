package com.example.downloadmanager.data.database

import androidx.room.TypeConverter
import com.example.downloadmanager.domain.model.ChunkStatus
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.EngineMode
import com.example.downloadmanager.domain.model.SchedulerMode
import com.example.downloadmanager.domain.model.StorageType
import com.example.downloadmanager.domain.model.TaskPriority

/** Room 枚举 ↔ TEXT 转换器：数据库中直接存储枚举名（如 "DOWNLOADING"） */
class DownloadConverters {

    @TypeConverter
    fun fromStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)

    @TypeConverter
    fun fromEngineMode(mode: EngineMode): String = mode.name

    @TypeConverter
    fun toEngineMode(value: String): EngineMode = EngineMode.valueOf(value)

    @TypeConverter
    fun fromSchedulerMode(mode: SchedulerMode): String = mode.name

    @TypeConverter
    fun toSchedulerMode(value: String): SchedulerMode = SchedulerMode.valueOf(value)

    @TypeConverter
    fun fromChunkStatus(status: ChunkStatus): String = status.name

    @TypeConverter
    fun toChunkStatus(value: String): ChunkStatus = ChunkStatus.valueOf(value)

    @TypeConverter
    fun fromPriority(priority: TaskPriority): String = priority.name

    @TypeConverter
    fun toPriority(value: String): TaskPriority = TaskPriority.valueOf(value)

    @TypeConverter
    fun fromStorageType(type: StorageType): String = type.name

    @TypeConverter
    fun toStorageType(value: String): StorageType =
        runCatching { StorageType.valueOf(value) }.getOrDefault(StorageType.PUBLIC)
}
