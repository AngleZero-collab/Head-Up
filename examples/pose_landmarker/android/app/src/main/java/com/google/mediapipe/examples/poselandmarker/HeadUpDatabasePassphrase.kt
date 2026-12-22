package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.system.Os
import android.util.Base64
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.SecureRandom

object HeadUpDatabasePassphrase {
    private const val PREFS_NAME = "headup_database_secret"
    private const val KEY = "sqlcipher_passphrase"
    private val sqliteHeader = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    @Synchronized
    fun createSupportFactory(context: Context, databaseName: String): SupportOpenHelperFactory {
        val app = context.applicationContext
        System.loadLibrary("sqlcipher")
        val file = app.getDatabasePath(databaseName)
        val prefs = HeadUpPrefs.encrypted(app, PREFS_NAME)
        val stored = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }
        val legacy = HeadUpPrefs.legacyFallback(app, PREFS_NAME)
        val existing = file.length() > 0
        val plaintext = existing && file.inputStream().use { input ->
            val header = ByteArray(sqliteHeader.size)
            input.read(header) == header.size && header.contentEquals(sqliteHeader)
        }
        // An old installation may have used private fallback storage while Keystore was unavailable.
        // Never replace an unreadable database or generate a different key for encrypted data.
        val passphrase = if (existing && !plaintext) {
            val candidates = listOfNotNull(stored, legacy.getString(KEY, null)).distinct()
            candidates.firstOrNull { key -> canRead(file, key) }
                ?: error("No available key can open the existing posture database")
        } else {
            stored ?: Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
        }
        if (stored != passphrase) {
            check(prefs.edit().putString(KEY, passphrase).commit()) { "Database key was not persisted" }
        }
        if (plaintext) encryptInPlace(file, passphrase)
        if (legacy.getString(KEY, null) == passphrase) legacy.edit().remove(KEY).apply()
        return SupportOpenHelperFactory(passphrase.toByteArray(Charsets.UTF_8))
    }

    // The default corruption handler can delete files. A key probe must never do so.
    private fun open(file: File, key: String, flags: Int): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.absolutePath, key, null, flags, { _, _ ->
            error("Cannot open the existing posture database")
        }, null)

    private fun canRead(file: File, key: String): Boolean = try {
        open(file, key, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT count(*) FROM sqlite_master", emptyArray()).use { it.moveToFirst() }
        }
    } catch (_: Exception) {
        false
    }

    private fun encryptInPlace(file: File, key: String) {
        val temp = File.createTempFile("headup-encrypted-", ".db", file.parentFile)
        try {
            val (version, expectedRows) = open(file, "", SQLiteDatabase.OPEN_READWRITE).use { db ->
                // Switching out of WAL checkpoints pending writes before the atomic replacement.
                db.rawQuery("PRAGMA journal_mode=DELETE", emptyArray()).use {
                    check(it.moveToFirst() && it.getString(0).equals("delete", ignoreCase = true))
                }
                val oldVersion = db.version
                val count = db.postureRecordCount()
                db.execSQL("ATTACH DATABASE ? AS encrypted KEY ?", arrayOf<Any>(temp.absolutePath, key))
                db.rawQuery("SELECT sqlcipher_export('encrypted')", emptyArray<String>()).use {
                    check(it.moveToFirst())
                }
                db.rawExecSQL("PRAGMA encrypted.user_version = $oldVersion")
                db.rawExecSQL("DETACH DATABASE encrypted")
                oldVersion to count
            }
            open(temp, key, SQLiteDatabase.OPEN_READONLY).use { db ->
                check(db.version == version)
                check(db.postureRecordCount() == expectedRows)
                db.rawQuery("PRAGMA quick_check", emptyArray()).use {
                    check(it.moveToFirst() && it.getString(0) == "ok")
                }
            }
            Os.rename(temp.absolutePath, file.absolutePath)
        } finally {
            temp.delete()
        }
    }

    private fun SQLiteDatabase.postureRecordCount(): Long =
        rawQuery("SELECT count(*) FROM posture_records", emptyArray()).use {
            check(it.moveToFirst())
            it.getLong(0)
        }
}
