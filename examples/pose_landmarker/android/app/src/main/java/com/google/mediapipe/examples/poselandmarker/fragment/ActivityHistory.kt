package com.google.mediapipe.examples.poselandmarker.fragment

import android.content.Context
import android.text.format.DateFormat
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import com.google.mediapipe.examples.poselandmarker.HeadUpAuthStore
import com.google.mediapipe.examples.poselandmarker.HeadUpRepository
import com.google.mediapipe.examples.poselandmarker.R
import java.util.Date

/** Stable names survive changes to generated R identifiers, ordering and UI language. */
internal data class ActivityEntry(val atMs: Long, val item: String, val outcome: String) {
    fun encode() = "$atMs|$item|$outcome"

    companion object {
        private val field = Regex("[a-z_]{1,48}")

        fun parse(raw: String): ActivityEntry? {
            val parts = raw.split('|', limit = 3)
            if (parts.size != 3 || !field.matches(parts[1]) || !field.matches(parts[2])) return null
            val at = parts[0].toLongOrNull()?.takeIf { it > 0 } ?: return null
            return ActivityEntry(at, parts[1], parts[2])
        }

        fun hatch(atMs: Long, egg: String, replay: Boolean): ActivityEntry? =
            if (replay) null else ActivityEntry(atMs, egg, "sunny_gold")
    }
}

internal class ActivityHistory(context: Context) {
    private val app = context.applicationContext
    val owner = HeadUpAuthStore.currentUserId(app)
    private val prefs = HeadUpRepository.getPrefs(app)
    fun isCurrent() = HeadUpAuthStore.currentUserId(app) == owner

    fun list(key: String): List<ActivityEntry> {
        if (!isCurrent()) return emptyList()
        return prefs.getStringSet(key, emptySet()).orEmpty()
            .mapNotNull(ActivityEntry::parse).sortedByDescending { it.atMs }
    }

    fun add(key: String, entry: ActivityEntry) {
        if (!isCurrent()) return
        val previous = prefs.getStringSet(key, emptySet()).orEmpty()
        prefs.edit { putStringSet(key, previous + entry.encode()) }
    }

    var selectedEgg: String?
        get() = if (isCurrent()) prefs.getString(SELECTED, null) else null
        set(value) { if (isCurrent()) prefs.edit { putString(SELECTED, value) } }
    var chapter: Int
        get() = if (isCurrent()) prefs.getInt(CHAPTER, 0) else 0
        set(value) { if (isCurrent()) prefs.edit { putInt(CHAPTER, value) } }

    companion object {
        const val COURSES = "course_history_v1"
        const val HATCHES = "hatch_history_v1"
        private const val SELECTED = "hatch_selected_v1"
        private const val CHAPTER = "hatch_chapter_v1"
    }
}

internal fun Context.historyDate(atMs: Long): String {
    val date = Date(atMs)
    return DateFormat.getMediumDateFormat(this).format(date) + "  " + DateFormat.getTimeFormat(this).format(date)
}

internal fun Context.showHistory(title: Int, entries: List<String>): AlertDialog =
    AlertDialog.Builder(this).setTitle(title)
        .apply {
            if (entries.isEmpty()) setMessage(R.string.history_empty)
            else setItems(entries.toTypedArray(), null)
        }
        .setPositiveButton(android.R.string.ok, null).show()
