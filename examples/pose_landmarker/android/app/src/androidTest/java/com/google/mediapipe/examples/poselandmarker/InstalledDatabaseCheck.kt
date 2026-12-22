package com.google.mediapipe.examples.poselandmarker

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledDatabaseCheck {
    @Test
    fun checkExistingStoreWithoutReadingPersonalFields() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("checkExistingStore") == "true")
        val runner = InstrumentationRegistry.getInstrumentation()
        val context = runner.targetContext
        assumeTrue(PostureDatabase.databaseFile(context).exists())
        val db = PostureDatabase.getInstance(context).openHelper.readableDatabase
        val check = db.query("PRAGMA quick_check").use {
            check(it.moveToFirst())
            it.getString(0)
        }
        assertEquals("ok", check)
        assertEquals(6, db.version)
        val counts = db.query("SELECT count(*), count(distinct userId) FROM posture_records").use {
            check(it.moveToFirst())
            it.getLong(0) to it.getLong(1)
        }
        runner.sendStatus(2, Bundle().apply {
            putString("stream", "SQLCipher quick_check=ok, version=6, total=${counts.first}, profiles=${counts.second}\n")
        })
    }
}
