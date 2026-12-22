package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

class PostureSyncWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        syncLock.withLock { syncPending() }
    }

    private suspend fun syncPending(): Result {
        try {
            // A scheduled worker must never log a user in or upload another account's data.
            val session = HeadUpAuthStore.freshSession(applicationContext)
                ?: return if (HeadUpAuthStore.grant(applicationContext) == null) Result.success() else Result.retry()
            val userId = session.userId
            val database = PostureDatabase.getInstance(applicationContext)
            val dao = database.postureRecordDao()
            val monitoringDao = database.monitoringDao()
            val pendingAggregates = monitoringDao.unsyncedAggregates(userId, AGGREGATE_BATCH_LIMIT)

            val service = HeadUpApiClient.authenticatedService(applicationContext, session)
            if (pendingAggregates.isNotEmpty()) {
                val aggregateResponse = service.syncPostureAggregates(
                    PostureAggregateBatchRequest(pendingAggregates.map { it.toUpload() }),
                )
                if (aggregateResponse.isSuccessful) {
                    monitoringDao.markAggregatesSynced(
                        userId, pendingAggregates.map { it.idempotencyKey },
                        System.currentTimeMillis(),
                    )
                } else if (aggregateResponse.code() in 500..599 || aggregateResponse.code() == 429) {
                    return Result.retry()
                } else {
                    return Result.failure()
                }
            }

            repeat(MAX_BATCHES) {
                val pending = dao.unsyncedRecords(userId, SYNC_BATCH_LIMIT)
                if (pending.isEmpty()) return Result.success()
                val payload = pending.toDailySyncPayload()
                val response = service.syncDailyReports(payload)
                if (response.isSuccessful) {
                    dao.markSynced(userId, pending.map { it.id }, System.currentTimeMillis())
                } else if (response.code() in 500..599 || response.code() == 429) {
                    return Result.retry()
                } else {
                    return Result.failure()
                }
            }
            return if (dao.unsyncedCount(userId) == 0) Result.success() else Result.retry()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Log.w(TAG, "Posture sync failed; WorkManager will retry later.")
            return Result.retry()
        }
    }

    private fun List<PostureRecordEntity>.toDailySyncPayload(): List<DailyReportSyncRequest> =
        groupBy { it.recordDateIso() }
            .map { (recordDate, records) ->
                val dangerEvents = records.countDangerEvents()
                val rapidFalls = records.count { it.isRapidFall }
                val denominator = maxOf(dangerEvents, rapidFalls, 1)
                DailyReportSyncRequest(
                    batchId = UUID.nameUUIDFromBytes(
                        records.joinToString("|") { "${it.id}:${it.timestampMs}" }.toByteArray(),
                    ).toString(),
                    recordDate = recordDate,
                    slouchCount = dangerEvents,
                    aiInterceptRate = (rapidFalls.toFloat() / denominator.toFloat()).coerceIn(0f, 1f),
                    petExp = records.petExp(),
                )
            }

    private fun DailyPostureAggregateEntity.toUpload() = PostureAggregateUpload(
        aggregateId = aggregateId,
        recordDate = recordDate,
        mode = mode,
        greenSeconds = greenSeconds,
        yellowSeconds = yellowSeconds,
        redSeconds = redSeconds,
        unknownSeconds = unknownSeconds,
        rawPoints = rawPoints,
        challengePoints = challengePoints,
        longestGreenStreakSeconds = longestGreenStreakSeconds,
        greenStreakCount = greenStreakCount,
        greenStreakTotalSeconds = greenStreakTotalSeconds,
        reminderCount = reminderCount,
        successfulCorrections = successfulCorrections,
        recoverySecondsTotal = recoverySecondsTotal,
        scoringVersion = scoringVersion,
        idempotencyKey = idempotencyKey,
    )

    private fun List<PostureRecordEntity>.countDangerEvents(): Int {
        var previousDanger = false
        var events = 0
        forEach { record ->
            val danger = record.zone == PostureZone.DANGER.name
            if (danger && !previousDanger) events++
            previousDanger = danger
        }
        return events
    }

    private fun PostureRecordEntity.recordDateIso(): String =
        DATE_FORMAT.get()!!.format(Date(timestampMs))

    private fun List<PostureRecordEntity>.petExp(): Int =
        filter { it.zone == PostureZone.SAFE.name }
            .sumOf { it.durationMs }
            .div(60_000L)
            .toInt()
            .coerceAtLeast(0)

    companion object {
        private const val TAG = "PostureSyncWorker"
        private val syncLock = Mutex()
        private const val MAX_BATCHES = 20
        private const val SYNC_BATCH_LIMIT = 900
        private const val AGGREGATE_BATCH_LIMIT = 100
        private val DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getDefault()
                }
        }
    }
}

object PostureSyncScheduler {
    private const val PERIODIC_WORK_NAME = "headup-posture-sync"
    private const val ONE_TIME_WORK_NAME = "headup-posture-sync-now"

    // ADB reverse reaches the local development server even without Wi-Fi.
    internal fun syncNetworkType(debug: Boolean, apiBaseUrl: String): NetworkType =
        if (debug && apiBaseUrl == "http://127.0.0.1:8000/") NetworkType.NOT_REQUIRED
        else NetworkType.UNMETERED

    private val syncConstraints by lazy {
        Constraints.Builder()
            .setRequiredNetworkType(syncNetworkType(BuildConfig.DEBUG, BuildConfig.HEADUP_API_BASE_URL))
            .setRequiresBatteryNotLow(true)
            .build()
    }

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<PostureSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(syncConstraints)
            .addTag(PERIODIC_WORK_NAME)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun enqueueOneTime(context: Context) {
        val request = OneTimeWorkRequestBuilder<PostureSyncWorker>()
            .setConstraints(syncConstraints)
            .addTag(ONE_TIME_WORK_NAME)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
