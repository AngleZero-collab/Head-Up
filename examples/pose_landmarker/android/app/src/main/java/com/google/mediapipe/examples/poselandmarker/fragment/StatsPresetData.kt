package com.google.mediapipe.examples.poselandmarker.fragment

import com.google.mediapipe.examples.poselandmarker.DailyHealthTrendSummary
import com.google.mediapipe.examples.poselandmarker.DailyPostureSummary
import com.google.mediapipe.examples.poselandmarker.PostureDashboard
import java.util.Calendar

/** Fixed presentation values, used only by the stats view; never stored or synced. */
internal object StatsPresetData {
    // Empty reports also cover initial loading and failed reads; existing files are untouched.
    fun shouldUsePreset(dashboard: PostureDashboard): Boolean = !hasRecords(dashboard)

    fun hasRecords(dashboard: PostureDashboard): Boolean =
        dashboard.today.totalSeconds > 0L || dashboard.today.dangerEvents > 0 ||
            dashboard.todayHealth.hasRecords() ||
            dashboard.week.any { it.totalSeconds > 0L || it.dangerEvents > 0 } ||
            dashboard.weekHealth.any { it.hasRecords() }

    private fun DailyHealthTrendSummary.hasRecords(): Boolean =
        totalSeconds > 0L || dangerEvents > 0 || closeScreenSeconds > 0L ||
            veryCloseScreenSeconds > 0L || shoulderImbalanceEvents > 0 || rapidFallEvents > 0 ||
            averageAngleDegrees != 0 || peakAngleDegrees != 0 || averageScreenDistanceCm != null

    fun dashboard(nowMs: Long = System.currentTimeMillis()): PostureDashboard {
        val day = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -6)
        }
        // Safe, warning and danger minutes, followed by danger events.
        val values = listOf(
            intArrayOf(110, 30, 10, 8),
            intArrayOf(125, 35, 20, 10),
            intArrayOf(140, 28, 12, 7),
            intArrayOf(115, 40, 25, 12),
            intArrayOf(155, 18, 7, 4),
            intArrayOf(138, 30, 12, 8),
            intArrayOf(126, 36, 18, 16),
        )
        val weekHealth = values.map { (safe, warning, danger, events) ->
            DailyHealthTrendSummary(
                dayStartMs = day.timeInMillis,
                safeSeconds = safe * 60L,
                warningSeconds = warning * 60L,
                dangerSeconds = danger * 60L,
                dangerEvents = events,
                averageAngleDegrees = 16,
                peakAngleDegrees = 38,
                closeScreenSeconds = 24 * 60L,
                veryCloseScreenSeconds = 6 * 60L,
                shoulderImbalanceEvents = 5,
                rapidFallEvents = 2,
                averageScreenDistanceCm = 42,
            ).also { day.add(Calendar.DAY_OF_YEAR, 1) }
        }
        val week = weekHealth.map {
            DailyPostureSummary(it.dayStartMs, it.safeSeconds, it.warningSeconds, it.dangerSeconds, it.dangerEvents)
        }
        return PostureDashboard(
            today = week.last(),
            week = week,
            todayHealth = weekHealth.last(),
            weekHealth = weekHealth,
        )
    }
}
