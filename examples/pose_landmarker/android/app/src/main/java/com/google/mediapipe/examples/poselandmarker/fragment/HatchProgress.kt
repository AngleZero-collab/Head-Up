package com.google.mediapipe.examples.poselandmarker.fragment

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Both modes contribute to the same daily target. Today may still be in progress. */
internal data class HatchProgress(val goodMinutes: Long, val consecutiveDays: Int) {
    companion object {
        const val DAILY_GOAL_SECONDS = 30L * 60

        fun fromDaily(greenSeconds: Map<String, Long>, now: Calendar): HatchProgress {
            val day = now.clone() as Calendar
            val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = day.timeZone }
            fun metGoal() = greenSeconds.getOrDefault(formatter.format(day.time), 0L) >= DAILY_GOAL_SECONDS
            if (!metGoal()) day.add(Calendar.DAY_OF_YEAR, -1)
            var streak = 0
            while (metGoal() && streak < 7) {
                streak++
                day.add(Calendar.DAY_OF_YEAR, -1)
            }
            return HatchProgress(greenSeconds.values.sum() / 60L, streak)
        }
    }
}
