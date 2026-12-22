package com.google.mediapipe.examples.poselandmarker

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class SharedReadingTest {
    @Test fun stableScopedKeysAndNoPersonalFields() {
        val row = PostureRecordEntity(8, "secret-owner", 123456L, 1270L, 5, 4.8f, 3, 1,
            null, .9f, "SAFE", "private-source")
        val zone = TimeZone.getTimeZone("GMT+08:00")
        val shared = row.toSharedReading(zone)
        val json = Gson().toJson(SampleShare(listOf(shared)))
        assertEquals(480, shared.offset)
        assertEquals(1270L, shared.duration)
        assertEquals(shared, row.toSharedReading(zone))
        assertNotEquals(shared.sampleId, row.copy(userId = "other").toSharedReading(zone).sampleId)
        assertFalse(json.contains(row.userId))
        assertFalse(json.contains(row.source))
        assertTrue(json.contains("\"timestamp_ms\":123456"))
    }
}
