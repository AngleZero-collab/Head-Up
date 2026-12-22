package com.google.mediapipe.examples.poselandmarker

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountDatabaseTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun record(owner: String) = PostureRecordEntity(
        userId = owner, timestampMs = 1000, durationMs = 500, angleDegrees = 5,
        rawAngleDegrees = 5f, neckFlexionDegrees = 4, shoulderBalanceDegrees = 1,
        screenDistanceCm = 35, landmarkConfidence = 0.95f, zone = "SAFE", source = "test",
    )

    @Test
    fun onlyOwnRowsAreReadSyncedAndReset() {
        val db = Room.inMemoryDatabaseBuilder(context, PostureDatabase::class.java).build()
        try {
            val dao = db.postureRecordDao()
            for (owner in listOf("A", "B")) {
                dao.insert(record(owner))
                db.monitoringDao().upsertEnrollment(ChallengeEnrollmentEntity(owner, true, "campus", 1L, 1L))
            }
            val a = dao.unsyncedRecords("A", 10).single()
            val b = dao.recordsBetween("B", 0, 2000).single()
            assertEquals("A", a.userId)
            assertEquals("B", b.userId)
            assertEquals(listOf(b), dao.exportPage("B", Long.MIN_VALUE, 0))
            dao.markSynced("A", listOf(a.id, b.id), 5)
            assertEquals(0, dao.unsyncedCount("A"))
            assertEquals(1, dao.unsyncedCount("B"))
            db.resetUser("A")
            assertEquals(0, dao.count("A"))
            assertEquals(null, db.monitoringDao().enrollment("A"))
            assertEquals(1, dao.count("B"))
            assertTrue(db.monitoringDao().enrollment("B")!!.enrolled)
        } finally {
            db.close()
        }
    }

    @Test
    fun resetRollsBackAllTablesWhenOneDeleteFails() {
        val db = Room.inMemoryDatabaseBuilder(context, PostureDatabase::class.java).build()
        try {
            db.postureRecordDao().insert(record("A"))
            db.monitoringDao().upsertEnrollment(ChallengeEnrollmentEntity("A", true, "campus", 1L, 1L))
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_delete BEFORE DELETE ON challenge_enrollments " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END",
            )
            assertTrue(runCatching { db.resetUser("A") }.isFailure)
            assertEquals(1, db.postureRecordDao().count("A"))
            assertTrue(db.monitoringDao().enrollment("A")!!.enrolled)
        } finally {
            db.close()
        }
    }

    @Test
    fun unreadableFileIsNeverReplaced() {
        val name = "unreadable-${System.nanoTime()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val original = ByteArray(4096) { (it % 251).toByte() }
        try {
            file.writeBytes(original)
            val opened = runCatching { HeadUpDatabasePassphrase.createSupportFactory(context, name) }
            assertFalse(opened.isSuccess)
            assertTrue(file.readBytes().contentEquals(original))
        } finally {
            context.deleteDatabase(name)
        }
    }
}
