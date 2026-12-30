package com.example.downloadmanager.data.database

import android.content.Context
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room v4 → v5 迁移测试。
 *
 * 因为历史 schema（v1-v4）此前未开启导出，这里直接用 SQL 重建 v4 表结构并写入代表性旧数据，
 * 再执行 [DownloadDatabase.MIGRATION_4_5]，验证：
 * - 新增列 finalUri / storageType / mimeType 是否正确创建；
 * - storageType 默认值是否为 'PUBLIC'，finalUri / mimeType 是否默认 NULL；
 * - 旧任务（状态、URL、文件名、已下载字节、优先级）与分段/Chunk 数据是否完整保留。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration4To5Test {

    private lateinit var db: SupportSQLiteDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name("migration-4-to-5.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createV4Schema(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        factory.create(config).writableDatabase.also {
            db = it
        }
        context.deleteDatabase("migration-4-to-5.db")
    }

    @After
    fun tearDown() {
        runCatching { db.close() }
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase("migration-4-to-5.db")
    }

    @Test
    fun `4到5迁移新增存储字段且保留旧数据`() {
        // 插入一条 v4 时代的已完成任务 + 一个 Segment + 一个 Chunk
        db.execSQL(
            "INSERT INTO download_tasks " +
                "(url, fileName, filePath, tempFilePath, status, totalBytes, downloadedBytes, progress, " +
                "createdAt, updatedAt, errorMessage, etag, supportsRange, strongEtag, lastModified, finalUrl, " +
                "engineMode, schedulerMode, segmentCount, activeConnections, maxConnections, priority, " +
                "checksumSha256, startedAt, completedAt, activeTimeMs, peakSpeedBps) " +
                "VALUES ('https://example.com/a.mp4', 'a.mp4', '/sdcard/Download/MyDownloader/a.mp4', " +
                "'/data/tmp/a.mp4.part', 'COMPLETED', 1024, 1024, 100, 1000, 2000, NULL, '\"etag\"', 1, " +
                "'\"etag\"', 'Mon, 01 Jan 2024 00:00:00 GMT', 'https://example.com/a.mp4', " +
                "'MULTI_RANGE', 'HYBRID_SPEED', 4, 0, 8, 'HIGH', 'abc', 1100, 2100, 5000, 100000)"
        )
        db.execSQL(
            "INSERT INTO download_segments (taskId, segmentIndex, startByte, endExclusive, downloadedBytes, completedBytes) " +
                "VALUES (1, 0, 0, 256, 256, 256)"
        )
        db.execSQL(
            "INSERT INTO download_chunks (taskId, segmentId, chunkIndex, startByte, endExclusive, downloadedBytes, status, retryCount) " +
                "VALUES (1, 1, 0, 0, 256, 256, 'COMPLETED', 0)"
        )

        // 执行真实迁移
        DownloadDatabase.MIGRATION_4_5.migrate(db)

        // 新增列存在
        val columns = tableColumns(db, "download_tasks")
        assertTrue("finalUri 列缺失", columns.contains("finalUri"))
        assertTrue("storageType 列缺失", columns.contains("storageType"))
        assertTrue("mimeType 列缺失", columns.contains("mimeType"))

        // 旧数据保留，且新字段使用合理默认值
        db.query("SELECT status, url, fileName, downloadedBytes, priority, storageType, finalUri, mimeType " +
            "FROM download_tasks WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("COMPLETED", c.getString(0))
            assertEquals("https://example.com/a.mp4", c.getString(1))
            assertEquals("a.mp4", c.getString(2))
            assertEquals(1024L, c.getLong(3))
            assertEquals("HIGH", c.getString(4))
            assertEquals("PUBLIC", c.getString(5))
            assertNull(c.getString(6))
            assertNull(c.getString(7))
        }

        // Segment / Chunk 数据保留
        db.query("SELECT COUNT(*) FROM download_segments WHERE taskId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM download_chunks WHERE taskId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
    }

    @Test
    fun `迁移后未指定存储类型的新插入行默认 PUBLIC`() {
        db.execSQL(
            "INSERT INTO download_tasks " +
                "(url, fileName, filePath, tempFilePath, status, totalBytes, downloadedBytes, progress, " +
                "createdAt, updatedAt, engineMode, schedulerMode, segmentCount, activeConnections, maxConnections, " +
                "priority, activeTimeMs, peakSpeedBps, supportsRange) " +
                "VALUES ('https://example.com/b.bin', 'b.bin', '/sdcard/b.bin', '/data/b.bin.part', 'DOWNLOADING', " +
                "-1, 0, 0, 1, 1, 'SINGLE', 'HYBRID_SPEED', 0, 0, 1, 'NORMAL', 0, 0, 0)"
        )
        DownloadDatabase.MIGRATION_4_5.migrate(db)
        db.query("SELECT storageType FROM download_tasks WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("PUBLIC", c.getString(0))
        }
    }

    private fun tableColumns(db: SupportSQLiteDatabase, table: String): Set<String> {
        val columns = HashSet<String>()
        db.query("PRAGMA table_info(`$table`)").use { c ->
            if (c.moveToFirst()) {
                do {
                    columns.add(c.getString(c.getColumnIndexOrThrow("name")))
                } while (c.moveToNext())
            }
        }
        return columns
    }

    private fun createV4Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `download_tasks` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `url` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `filePath` TEXT NOT NULL,
                `tempFilePath` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `totalBytes` INTEGER NOT NULL,
                `downloadedBytes` INTEGER NOT NULL,
                `progress` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `errorMessage` TEXT,
                `etag` TEXT,
                `supportsRange` INTEGER NOT NULL,
                `strongEtag` TEXT,
                `lastModified` TEXT,
                `finalUrl` TEXT,
                `engineMode` TEXT NOT NULL,
                `schedulerMode` TEXT NOT NULL,
                `segmentCount` INTEGER NOT NULL,
                `activeConnections` INTEGER NOT NULL,
                `maxConnections` INTEGER NOT NULL,
                `priority` TEXT NOT NULL,
                `checksumSha256` TEXT,
                `startedAt` INTEGER,
                `completedAt` INTEGER,
                `activeTimeMs` INTEGER NOT NULL,
                `peakSpeedBps` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_tasks_status` ON `download_tasks` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_tasks_createdAt` ON `download_tasks` (`createdAt`)")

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
