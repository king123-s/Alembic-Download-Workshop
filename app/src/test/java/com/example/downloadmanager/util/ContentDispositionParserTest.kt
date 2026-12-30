package com.example.downloadmanager.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContentDispositionParserTest {

    @Test
    fun parsePlainQuotedFilename() {
        assertEquals("report.pdf", ContentDispositionParser.parseFilename("attachment; filename=\"report.pdf\""))
    }

    @Test
    fun parsePlainUnquotedFilename() {
        assertEquals("file.bin", ContentDispositionParser.parseFilename("attachment; filename=file.bin"))
    }

    @Test
    fun parseRfc5987StarTakesPriority() {
        // filename* 应优先于 filename
        val header = "attachment; filename=\"fallback.txt\"; filename*=UTF-8''%E4%B8%AD%E6%96%87.pdf"
        assertEquals("中文.pdf", ContentDispositionParser.parseFilename(header))
    }

    @Test
    fun parseRfc5987WithLanguageTag() {
        assertEquals("naïve.txt", ContentDispositionParser.parseFilename("attachment; filename*=UTF-8'en'na%C3%AFve.txt"))
    }

    @Test
    fun parseInvalidOrBlankReturnsNull() {
        assertNull(ContentDispositionParser.parseFilename(null))
        assertNull(ContentDispositionParser.parseFilename(""))
        assertNull(ContentDispositionParser.parseFilename("inline"))
    }
}
