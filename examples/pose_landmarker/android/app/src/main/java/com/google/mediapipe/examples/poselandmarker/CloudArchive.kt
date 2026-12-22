package com.google.mediapipe.examples.poselandmarker

import android.content.SharedPreferences
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class SavePart(val kind: String, val digest: String, val rows: Int)
data class SaveManifest(val version: Int, val revision: String?, val parts: List<SavePart>)
data class SaveRevision(val revision: String, val saved_ms: Long)

/** Format 1 is an explicit allowlist. Never include an entire preferences file or SQLCipher database. */
internal object CloudArchive {
    private const val MAX_EXPANDED = 4 * 1024 * 1024
    private val tables = mapOf(
        "posture_records" to "timestampMs durationMs angleDegrees rawAngleDegrees neckFlexionDegrees shoulderBalanceDegrees screenDistanceCm landmarkConfidence zone source isRapidFall isSynced syncedAtMs angularVelocity parallaxCosineRatio isStable isFeatureSynced featureSyncedAtMs",
        "monitoring_sessions" to "sessionId mode startedAtMs endedAtMs timezone scoringVersion eligibleForRanking finalState",
        "posture_windows" to "windowId sessionId startTimeMs endTimeMs postureState averageConfidence durationSeconds greenSeconds yellowSeconds redSeconds unknownSeconds scoreDelta challengePointsDelta comboMultiplier scoringVersion mode isSynced",
        "daily_posture_aggregates" to "recordDate mode greenSeconds yellowSeconds redSeconds unknownSeconds validSeconds rawPoints challengePoints postureScore longestGreenStreakSeconds greenStreakCount greenStreakTotalSeconds reminderCount successfulCorrections recoverySecondsTotal averageRecoverySeconds observationSeconds guardingSeconds scoringVersion updatedAtMs isSynced syncedAtMs",
        "reminder_events" to "reminderId sessionId triggeredAtMs postureState correctedAtMs recoverySeconds successfulCorrection soundUsed vibrationUsed visualUsed isSynced",
        "education_profiles" to "countryCode schoolId gradeCode educationStage publicAlias leaderboardOptIn parentConsentStatus updatedAtMs isSynced",
        "challenge_enrollments" to "enrolled challengeCode joinedAtMs updatedAtMs",
    ).mapValues { it.value.split(" ") }

    private val longKeys = setOf("state_day", "good_seconds", "warning_seconds", "danger_seconds", "last_updated")
    private val intKeys = setOf("eye_rest_count", "consecutive_days", "dragon_energy", "dragon_level", "dragon_bond", "coins", "hatch_chapter_v1")
    private val stringKeys = setOf("selected_dragon", "hatch_selected_v1")
    private val setKeys = setOf("owned_items", "equipped_items", "claimed_tasks", "course_history_v1", "hatch_history_v1")

    fun progress(values: Map<String, *>): JsonObject = JsonObject().apply {
        for (key in longKeys + intKeys) (values[key] as? Number)?.let { addProperty(key, it) }
        for (key in stringKeys) (values[key] as? String)?.let { addProperty(key, it) }
        for (key in setKeys) (values[key] as? Set<*>)?.let { set ->
            add(key, JsonArray().apply { set.filterIsInstance<String>().sorted().forEach { add(it) } })
        }
    }

    fun applyProgress(prefs: SharedPreferences, data: JsonObject): SharedPreferences.Editor {
        val edit = prefs.edit()
        val localDay = prefs.getLong("state_day", 0L)
        val cloudDay = data.get("state_day")?.asLong ?: 0L
        if (cloudDay >= localDay) {
            for (key in longKeys) data.get(key)?.let {
                edit.putLong(key, if (localDay == cloudDay) maxOf(prefs.getLong(key, 0L), it.asLong) else it.asLong)
            }
        }
        for (key in intKeys) data.get(key)?.let {
            if (key != "eye_rest_count") edit.putInt(key, it.asInt)
            else if (cloudDay >= localDay) edit.putInt(key,
                if (localDay == cloudDay) maxOf(prefs.getInt(key, 0), it.asInt) else it.asInt)
        }
        for (key in stringKeys) data.get(key)?.let { edit.putString(key, it.asString) }
        for (key in setKeys) data.get(key)?.let {
            if (key == "claimed_tasks" && cloudDay < localDay) return@let
            val incoming = it.asJsonArray.map { value -> value.asString }.toSet()
            val keepLocal = key != "equipped_items" && (key != "claimed_tasks" || localDay == cloudDay)
            edit.putStringSet(key, if (keepLocal) incoming + prefs.getStringSet(key, emptySet()).orEmpty() else incoming)
        }
        return edit
    }

    fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    fun encode(json: JsonArray): ByteArray {
        val data = json.toString().toByteArray()
        require(data.size <= MAX_EXPANDED)
        return ByteArrayOutputStream().use { buffer ->
            GZIPOutputStream(buffer).use { it.write(data) }
            buffer.toByteArray().also { require(it.size <= 1024 * 1024) }
        }
    }

    fun decode(part: SavePart, bytes: ByteArray): JsonArray {
        require(digest(bytes) == part.digest)
        val data = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(data.size() + count <= MAX_EXPANDED)
                data.write(buffer, 0, count)
            }
        }
        val rows = JsonParser.parseString(data.toString("UTF-8")).asJsonArray
        require(rows.size() == part.rows)
        return rows
    }

    suspend fun snapshot(
        db: SupportSQLiteDatabase, owner: String, progress: JsonObject,
        emit: suspend (SavePart, ByteArray) -> Unit,
    ) {
        suspend fun batch(kind: String, rows: JsonArray) {
            val bytes = encode(rows)
            emit(SavePart(kind, digest(bytes), rows.size()), bytes)
        }
        batch("progress", JsonArray().apply { add(progress) })
        for ((table, columns) in tables) {
            // Bound each pass even if the camera keeps recording while the backup runs.
            val stop = db.query("SELECT max(rowid) FROM $table WHERE userId=?", arrayOf(owner)).use {
                if (it.moveToFirst()) it.getLong(0) else 0L
            }
            var after = 0L
            while (after < stop) {
                val rows = JsonArray()
                db.query("SELECT rowid, ${columns.joinToString()} FROM $table " +
                    "WHERE userId=? AND rowid>? AND rowid<=? ORDER BY rowid LIMIT 1500",
                    arrayOf(owner, after, stop)).use { cursor ->
                    while (cursor.moveToNext()) {
                        after = cursor.getLong(0)
                        val row = JsonArray()
                        for (i in 1 until cursor.columnCount) when (cursor.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> row.add(JsonNull.INSTANCE)
                            Cursor.FIELD_TYPE_INTEGER -> row.add(cursor.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> row.add(cursor.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> row.add(cursor.getString(i))
                            else -> error("Unsupported column")
                        }
                        rows.add(row)
                    }
                }
                if (rows.size() == 0) break
                batch(table, rows)
            }
        }
    }

    /** Remote content never decides SQL, owner, or primary keys belonging to another account. */
    fun merge(db: SupportSQLiteDatabase, owner: String, table: String, rows: JsonArray) {
        val columns = tables.getValue(table)
        val extras = when (table) {
            "monitoring_sessions" -> listOf("startedElapsedRealtimeMs", "deviceSessionId")
            "daily_posture_aggregates" -> listOf("aggregateId", "idempotencyKey")
            else -> emptyList()
        }
        val names = listOf("userId") + columns + extras
        val values = names.joinToString { "?" }
        val query = if (table == "posture_records") {
            "INSERT INTO posture_records (${names.joinToString()}) SELECT $values WHERE NOT EXISTS " +
                "(SELECT 1 FROM posture_records WHERE userId=? AND timestampMs=? AND durationMs=? AND source=? AND zone=?)"
        } else "INSERT OR IGNORE INTO $table (${names.joinToString()}) VALUES ($values)"
        db.compileStatement(query).use { sql ->
            for (element in rows) {
                val row = element.asJsonArray
                require(row.size() == columns.size)
                sql.clearBindings()
                sql.bindString(1, owner)
                row.forEachIndexed { i, value ->
                    val n = i + 2
                    when {
                        value.isJsonNull -> sql.bindNull(n)
                        value.asJsonPrimitive.isString -> sql.bindString(n, value.asString)
                        value.asString.toLongOrNull() != null -> sql.bindLong(n, value.asLong)
                        else -> sql.bindDouble(n, value.asDouble.also { require(it.isFinite()) })
                    }
                }
                val next = columns.size + 2
                when (table) {
                    "posture_records" -> {
                        sql.bindString(next, owner)
                        sql.bindLong(next + 1, row[0].asLong)
                        sql.bindLong(next + 2, row[1].asLong)
                        sql.bindString(next + 3, row[9].asString)
                        sql.bindString(next + 4, row[8].asString)
                    }
                    "monitoring_sessions" -> {
                        sql.bindLong(next, 0)
                        sql.bindString(next + 1, UUID.randomUUID().toString())
                    }
                    "daily_posture_aggregates" -> {
                        val id = "$owner|${row[0].asString}|${row[1].asString}"
                        sql.bindString(next, id)
                        sql.bindString(next + 1, "$id:${row[columns.indexOf("scoringVersion")]}:${row[columns.indexOf("updatedAtMs")]}")
                    }
                }
                sql.executeInsert()
            }
        }
    }
}
