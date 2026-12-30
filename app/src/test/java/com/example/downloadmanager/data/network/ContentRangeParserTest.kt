package com.example.downloadmanager.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContentRangeParserTest {

    @Test
    fun parse_validRange() {
        val range = ContentRangeParser.parse("bytes 200-1000/1234")
        assertEquals(ContentRange(200L, 1000L, 1234L), range)
    }

    @Test
    fun parse_unknownTotal() {
        val range = ContentRangeParser.parse("bytes 0-99/*")
        assertEquals(ContentRange(0L, 99L, null), range)
    }

    @Test
    fun parse_invalidHeaders() {
        assertNull(ContentRangeParser.parse(null))
        assertNull(ContentRangeParser.parse(""))
        assertNull(ContentRangeParser.parse("items 0-10/20"))
        assertNull(ContentRangeParser.parse("bytes 0-10"))
        assertNull(ContentRangeParser.parse("bytes */1234"))
    }

    @Test
    fun parseUnsatisfiedTotal_valid() {
        assertEquals(1234L, ContentRangeParser.parseUnsatisfiedTotal("bytes */1234"))
        assertEquals(1234L, ContentRangeParser.parseUnsatisfiedTotal("bytes * /1234"))
        assertNull(ContentRangeParser.parseUnsatisfiedTotal("bytes 0-1/10"))
        assertNull(ContentRangeParser.parseUnsatisfiedTotal(null))
    }
}
