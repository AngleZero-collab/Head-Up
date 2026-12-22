package com.google.mediapipe.examples.poselandmarker.fragment

import com.google.mediapipe.examples.poselandmarker.R

/** Stable course IDs used by account history independently of language and resource IDs. */
internal object RehabCourses {
    data class Course(val id: String, val category: Int, val title: Int, val summary: Int, val steps: IntArray) {
        val allowsPractice get() = category != 2
    }
    val all = listOf(
        Course("rehab_posture", 0, R.string.rehab_posture, R.string.rehab_posture_summary, intArrayOf(R.string.rehab_posture_step_0, R.string.rehab_posture_step_1, R.string.rehab_posture_step_2)),
        Course("rehab_shoulders", 0, R.string.rehab_shoulders, R.string.rehab_shoulders_summary, intArrayOf(R.string.rehab_shoulders_step_0, R.string.rehab_shoulders_step_1, R.string.rehab_shoulders_step_2)),
        Course("rehab_turn", 0, R.string.rehab_turn, R.string.rehab_turn_summary, intArrayOf(R.string.rehab_turn_step_0, R.string.rehab_turn_step_1, R.string.rehab_turn_step_2)),
        Course("rehab_distance", 1, R.string.rehab_distance, R.string.rehab_distance_summary, intArrayOf(R.string.rehab_distance_step_0, R.string.rehab_distance_step_1, R.string.rehab_distance_step_2)),
        Course("rehab_blink", 1, R.string.rehab_blink, R.string.rehab_blink_summary, intArrayOf(R.string.rehab_blink_step_0, R.string.rehab_blink_step_1, R.string.rehab_blink_step_2)),
        Course("rehab_screen", 1, R.string.rehab_screen, R.string.rehab_screen_summary, intArrayOf(R.string.rehab_screen_step_0, R.string.rehab_screen_step_1, R.string.rehab_screen_step_2)),
        Course("rehab_protection", 2, R.string.rehab_protection, R.string.rehab_protection_summary, intArrayOf(R.string.rehab_protection_step_0, R.string.rehab_protection_step_1, R.string.rehab_protection_step_2)),
        Course("rehab_daily", 2, R.string.rehab_daily, R.string.rehab_daily_summary, intArrayOf(R.string.rehab_daily_step_0, R.string.rehab_daily_step_1, R.string.rehab_daily_step_2)),
        Course("guardian_vision_routine", 1, R.string.guardian_vision_routine, R.string.guardian_routine_note, intArrayOf(R.string.guardian_eye_step_0, R.string.guardian_eye_step_1, R.string.guardian_eye_step_2)),
        Course("guardian_spine_routine", 0, R.string.guardian_spine_routine, R.string.guardian_routine_note, intArrayOf(R.string.guardian_neck_step_0, R.string.guardian_neck_step_1, R.string.guardian_neck_step_2)),
    )
}
