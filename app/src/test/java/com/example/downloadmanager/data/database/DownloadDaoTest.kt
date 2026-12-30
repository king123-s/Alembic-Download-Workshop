package com.example.downloadmanager.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.downloadmanager.domain.model.DownloadStatus
import com.example.downloadmanager.domain.model.StorageType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 下载任务 DAO 测试：验证 v5 新增存储字段（finalUri/storageType/mimeType）的持久化与读取一致性。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadDaoTest {

    private lateinit var db: DownloadDatabase
    private lateinit var dao: DownloadDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.downloadDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `markCompleted 持久化 SAF 存储字段并可读回`() = runBlocking {
        val id = dao.insert(
            DownloadEntity(
                url = "https://example.com/a.mp4",
                fileName = "a.mp4",
                filePath = "SAF/a.mp4",
                tempFilePath = "/tmp/a.mp4.part",
                status = DownloadStatus.DOWNLOADING,
                totalBytes = 100,
                downloadedBytes = 0,
                progress = 0,
                createdAt = 1,
                updatedAt = 1,
                errorMessage = null,
                etag = null,
                storageType = StorageType.SAF,
                mimeType = "video/mp4"
            )
        )

        dao.markCompleted(
            id = id,
            fileName = "a.mp4",
            filePath = "SAF/a.mp4",
            finalUri = "content://tree/doc/1",
            storageType = StorageType.SAF,
            mimeType = "video/mp4",
            downloadedBytes = 100,
            totalBytes = 100,
            checksumSha256 = "abc",
            now = 2
        )

        val task = dao.getById(id)
        assertNotNull(task)
        assertEquals(DownloadStatus.COMPLETED, task!!.status)
        assertEquals("content://tree/doc/1", task.finalUri)
        assertEquals(StorageType.SAF, task.storageType)
        assertEquals("video/mp4", task.mimeType)
    }

    @Test
    fun `默认存储类型为 PUBLIC 且 finalUri 为 null`() = runBlocking {
        val id = dao.insert(
            DownloadEntity(
                url = "https://example.com/b.bin",
                fileName = "b.bin",
                filePath = "/sdcard/Download/MyDownloader/b.bin",
                tempFilePath = "/tmp/b.bin.part",
                status = DownloadStatus.PENDING,
                totalBytes = -1,
                downloadedBytes = 0,
                progress = 0,
                createdAt = 1,
                updatedAt = 1,
                errorMessage = null,
                etag = null
            )
        )
        val task = dao.getById(id)
        assertNotNull(task)
        assertEquals(StorageType.PUBLIC, task!!.storageType)
        assertNull(task.finalUri)
        assertNull(task.mimeType)
    }
}
