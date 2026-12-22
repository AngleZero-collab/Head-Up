package com.google.mediapipe.examples.poselandmarker.fragment

import com.google.mediapipe.examples.poselandmarker.PostureDashboard
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class StatsPresetDataTest {
    @Test fun presetsAppearImmediatelyForEmptyReportsAndYieldToRealRecords() {
        val empty = PostureDashboard()
        // Initial state and a failed database refresh both leave an empty report.
        assertTrue(StatsPresetData.shouldUsePreset(empty))
        val loadedEmpty = empty.copy(weekHealth = listOf(empty.todayHealth.copy(dayStartMs = 1L)))
        assertTrue(StatsPresetData.shouldUsePreset(loadedEmpty))
        val recorded = loadedEmpty.copy(todayHealth = empty.todayHealth.copy(safeSeconds = 1L))
        assertFalse(StatsPresetData.shouldUsePreset(recorded))
        val partialWeek = loadedEmpty.copy(weekHealth = listOf(
            empty.todayHealth.copy(safeSeconds = 1L), empty.todayHealth,
        ))
        assertFalse(StatsPresetData.shouldUsePreset(partialWeek))
    }

    @Test fun emptyDateSlotsAreNotRecords() {
        val empty = PostureDashboard()
        val slots = (1..7).map { empty.todayHealth.copy(dayStartMs = it * 86_400_000L) }
        assertFalse(StatsPresetData.hasRecords(empty.copy(weekHealth = slots)))
    }

    @Test fun anyRealRecordPreventsPresetReplacement() {
        val empty = PostureDashboard()
        assertTrue(StatsPresetData.hasRecords(empty.copy(
            weekHealth = listOf(empty.todayHealth.copy(safeSeconds = 1L)),
        )))
        assertTrue(StatsPresetData.hasRecords(empty.copy(
            todayHealth = empty.todayHealth.copy(rapidFallEvents = 1),
        )))
        assertTrue(StatsPresetData.hasRecords(empty.copy(
            week = listOf(empty.today.copy(dangerEvents = 1)),
        )))
        assertTrue(StatsPresetData.hasRecords(empty.copy(
            today = empty.today.copy(warningSeconds = 1L),
        )))
    }

    @Test fun presetDatesRemainLocalMidnightAcrossDaylightSaving() {
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val now = Calendar.getInstance().apply {
                clear()
                set(2026, Calendar.MARCH, 10, 15, 30)
            }
            val dashboard = StatsPresetData.dashboard(now.timeInMillis)
            assertEquals(7, dashboard.weekHealth.size)
            dashboard.weekHealth.forEachIndexed { index, summary ->
                val day = Calendar.getInstance().apply { timeInMillis = summary.dayStartMs }
                assertEquals(4 + index, day.get(Calendar.DAY_OF_MONTH))
                assertEquals(0, day.get(Calendar.HOUR_OF_DAY))
                assertEquals(0, day.get(Calendar.MINUTE))
                assertTrue(summary.totalSeconds > 0L)
            }
            assertEquals(dashboard.weekHealth.last(), dashboard.todayHealth)
            assertEquals(dashboard.week.last(), dashboard.today)
            assertEquals(dashboard.todayHealth.totalSeconds, dashboard.today.totalSeconds)
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }
}
