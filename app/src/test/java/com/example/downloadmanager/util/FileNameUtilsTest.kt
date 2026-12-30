package com.example.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileNameUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun inferFromUrl_decodesLastPathSegment() {
        assertEquals("report 2024.pdf", FileNameUtils.inferFromUrl("https://example.com/files/report%202024.pdf?token=abc#frag"))
        assertEquals("a+b.bin", FileNameUtils.inferFromUrl("https://example.com/a+b.bin"))
    }

    @Test
    fun inferFromUrl_emptyPathFallsBackToDefault() {
        assertEquals("download.bin", FileNameUtils.inferFromUrl("https://example.com/"))
        assertEquals("download.bin", FileNameUtils.inferFromUrl("https://example.com"))
    }

    @Test
    fun inferFromUrl_trailingSlashUsesLastNonEmptySegment() {
        assertEquals("archive.zip", FileNameUtils.inferFromUrl("https://example.com/dir/archive.zip/"))
    }

    @Test
    fun sanitize_stripsPathTraversalAndIllegalChars() {
        assertEquals("evil.txt", FileNameUtils.sanitize("../../evil.txt"))
        assertEquals("a_b_c_.txt", FileNameUtils.sanitize("a:b*c?.txt"))
        assertEquals("download.bin", FileNameUtils.sanitize("   "))
        assertEquals("download.bin", FileNameUtils.sanitize("..."))
    }

    @Test
    fun resolveBaseName_prefersUserInputOtherwiseUrl() {
        assertEquals("custom.mp4", FileNameUtils.resolveBaseName("  custom.mp4  ", "https://example.com/other.mp4"))
        assertEquals("other.mp4", FileNameUtils.resolveBaseName("", "https://example.com/other.mp4"))
        assertEquals("other.mp4", FileNameUtils.resolveBaseName(null, "https://example.com/other.mp4"))
    }

    @Test
    fun splitExtension_handlesEdgeCases() {
        assertEquals("a.tar" to "gz", FileNameUtils.splitExtension("a.tar.gz"))
        assertEquals("noext" to "", FileNameUtils.splitExtension("noext"))
        assertEquals(".hidden" to "", FileNameUtils.splitExtension(".hidden"))
    }

    @Test
    fun resolveUniqueName_avoidsReservedNamesAndDiskFiles() {
        val dir: File = tempFolder.root
        assertEquals("a.txt", FileNameUtils.resolveUniqueName(dir, "a.txt", emptySet()))

        File(dir, "a.txt").writeText("x")
        assertEquals("a (1).txt", FileNameUtils.resolveUniqueName(dir, "a.txt", emptySet()))

        File(dir, "a (1).txt.part").writeText("partial")
        assertEquals("a (2).txt", FileNameUtils.resolveUniqueName(dir, "a.txt", emptySet()))

        // 磁盘上已有 a.txt 与 a (1).txt.part，且 a.txt / a (1).txt / a (2).txt 均被数据库占用 → 只能取 a (3).txt
        assertEquals("a (3).txt", FileNameUtils.resolveUniqueName(dir, "a.txt", setOf("a.txt", "a (1).txt", "a (2).txt")))
        assertEquals("noext (1)", FileNameUtils.resolveUniqueName(dir, "noext", setOf("noext")))
    }

    @Test
    fun formatBytes_and_formatSpeed() {
        assertEquals("0 B", FileNameUtils.formatBytes(0))
        assertEquals("512 B", FileNameUtils.formatBytes(512))
        assertEquals("1.00 KB", FileNameUtils.formatBytes(1024))
        assertEquals("1.50 MB", FileNameUtils.formatBytes(1536 * 1024))
        assertEquals("未知", FileNameUtils.formatBytes(-1))
        assertEquals("2.00 KB/s", FileNameUtils.formatSpeed(2048))
        assertEquals("", FileNameUtils.formatSpeed(0))
        assertFalse(FileNameUtils.formatBytes(150 * 1024 * 1024).contains("."))
    }
}
