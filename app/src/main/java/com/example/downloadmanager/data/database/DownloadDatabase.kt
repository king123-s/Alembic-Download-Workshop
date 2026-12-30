package com.example.downloadmanager.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DownloadEntity::class,
        DownloadSegmentEntity::class,
        DownloadChunkEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(DownloadConverters::class)
abstract class DownloadDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun segmentChunkDao(): SegmentChunkDao

    companion object {
        /**
         * v1 → v2：为多连接分段下载扩展字段与新增 Segment/Chunk 表。
         * 旧任务全部保留并默认标记为 SINGLE 模式；不删除任何现有数据。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE download_tasks ADD COLUMN supportsRange INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN strongEtag TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN lastModified TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN finalUrl TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN engineMode TEXT NOT NULL DEFAULT 'SINGLE'")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN schedulerMode TEXT NOT NULL DEFAULT 'HYBRID_SPEED'")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN segmentCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN activeConnections INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN maxConnections INTEGER NOT NULL DEFAULT 1")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_segments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `segmentIndex` INTEGER NOT NULL,
                        `startByte` INTEGER NOT NULL,
                        `endExclusive` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `completedBytes` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_segments_taskId_segmentIndex` " +
                        "ON `download_segments` (`taskId`, `segmentIndex`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_chunks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `segmentId` INTEGER NOT NULL,
                        `chunkIndex` INTEGER NOT NULL,
                        `startByte` INTEGER NOT NULL,
                        `endExclusive` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `ownerLeaseId` TEXT,
                        `leaseExpireAt` INTEGER,
                        `lastErrorCode` TEXT,
                        `nextRetryAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_chunks_taskId_status_nextRetryAt` " +
                        "ON `download_chunks` (`taskId`, `status`, `nextRetryAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_chunks_segmentId_status_chunkIndex` " +
                        "ON `download_chunks` (`segmentId`, `status`, `chunkIndex`)"
                )
            }
        }

        /**
         * v2 → v3：新增任务优先级与完成后的 SHA-256 摘要字段。
         * 旧任务全部默认 NORMAL 优先级、摘要为 null，不删除任何现有数据。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN priority TEXT NOT NULL DEFAULT 'NORMAL'")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN checksumSha256 TEXT")
            }
        }

        /**
         * v3 → v4：新增时间属性与性能属性。
         * startedAt/completedAt 可空（旧任务尚未开始/完成）；activeTimeMs/peakSpeedBps 默认 0。
         * 不删除任何现有数据。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN startedAt INTEGER")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN completedAt INTEGER")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN activeTimeMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN peakSpeedBps INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v4 → v5：新增最终文件存储能力（公共目录 / SAF 自定义目录）。
         * - finalUri：SAF 交付后的 content:// Uri，公共目录为 null；
         * - storageType：PUBLIC / SAF，旧任务默认 PUBLIC（保持原有绝对路径语义）；
         * - mimeType：最终文件 MIME 类型。
         * 不删除任何现有数据，旧记录继续按 PUBLIC 绝对路径处理。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN finalUri TEXT")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN storageType TEXT NOT NULL DEFAULT 'PUBLIC'")
                db.execSQL("ALTER TABLE download_tasks ADD COLUMN mimeType TEXT")
            }
        }
    }
}
