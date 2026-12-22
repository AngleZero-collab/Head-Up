package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class Renewal(@SerializedName("refresh_token") val token: String)
data class LiveConsent(val confirmed: Boolean)
data class LiveGrant(val publisher: String)
data class LiveReading(val zone: String, val angle: Int, val neck: Int, val shoulder: Int, val distance: Int?)
data class LivePulse(
    val publisher: String, val day: String, val offset: Int, val monitoring: Boolean,
    val seconds: Long, val safe: Long, val warning: Long, val danger: Long, val unknown: Long,
    val reading: LiveReading?,
)

/** One foreground UI + camera service share a single reporting loop. */
object LiveSharing {
    private const val PUBLISHER = "live_grant_v1"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = mutableSetOf<Context>()
    private var job: Job? = null
    private data class Recent(val owner: String, val reading: LiveReading, val first: Long, val last: Long)
    @Volatile private var latest: Recent? = null

    fun onReading(owner: String, metrics: PostureMetrics) {
        if (BuildConfig.PLAY_OFFLINE) return
        val time = SystemClock.elapsedRealtime()
        val start = latest?.takeIf { it.owner == owner && time - it.last < 6000 }?.first ?: time
        latest = Recent(owner, LiveReading(metrics.zone.name, metrics.angleDegrees,
            metrics.neckFlexionDegrees, metrics.shoulderBalanceDegrees, metrics.screenDistanceCm), start, time)
    }

    @Synchronized fun attach(owner: Context) {
        if (BuildConfig.PLAY_OFFLINE) return
        active.add(owner)
        if (job?.isActive == true) return
        val app = owner.applicationContext
        job = scope.launch {
            while (isActive) {
                try {
                    val session = HeadUpAuthStore.freshSession(app)
                    if (session != null && HeadUpAuthStore.role(app) != "guest") send(app, session)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A failed pulse is dropped. Never replay stale measurements as current readings.
                }
                delay(8000)
            }
        }
    }

    @Synchronized fun detach(owner: Context) {
        active.remove(owner)
        if (active.isEmpty()) {
            job?.cancel()
            job = null
            latest = null
        }
    }

    fun enabled(context: Context) = HeadUpRepository.getPrefs(context).contains(PUBLISHER)

    suspend fun setEnabled(context: Context, enable: Boolean) {
        val session = requireNotNull(HeadUpAuthStore.freshSession(context))
        val prefs = HeadUpRepository.getPrefs(context)
        val api = HeadUpApiClient.authenticatedService(context, session)
        if (enable) {
            val result = api.enableLive(LiveConsent(true))
            if (!result.isSuccessful) throw retrofit2.HttpException(result)
            val token = requireNotNull(result.body()).publisher
            check(session == HeadUpAuthStore.session(context))
            prefs.edit { putString(PUBLISHER, token) }
        } else {
            prefs.edit { remove(PUBLISHER) }
            check(api.disableLive().isSuccessful)
        }
    }

    fun signOut(context: Context) {
        latest = null
        HeadUpRepository.getPrefs(context).edit { remove(PUBLISHER) }
        val grant = HeadUpAuthStore.grant(context) ?: return
        scope.launch { runCatching { HeadUpApiClient.service.revokeGrant(Renewal(grant)) } }
    }

    private suspend fun send(app: Context, session: HeadUpAuthStore.Session) {
        val prefs = synchronized(HeadUpRepository) {
            if (HeadUpAuthStore.currentUserId(app) != session.userId) return
            HeadUpRepository.getPrefs(app)
        }
        val publisher = prefs.getString(PUBLISHER, null) ?: return
        val today = Calendar.getInstance()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(today.time)
        val offset = TimeZone.getDefault().getOffset(today.timeInMillis) / 60000
        val db = PostureDatabase.getInstance(app)
        val dayTotals = db.monitoringDao().aggregatesBetween(session.userId, day, day)
        val times = if (dayTotals.isNotEmpty()) {
            longArrayOf(dayTotals.sumOf { it.greenSeconds } * 1000, dayTotals.sumOf { it.yellowSeconds } * 1000,
                dayTotals.sumOf { it.redSeconds } * 1000, dayTotals.sumOf { it.unknownSeconds } * 1000)
        } else {
            today.set(Calendar.HOUR_OF_DAY, 0)
            today.set(Calendar.MINUTE, 0)
            today.set(Calendar.SECOND, 0)
            today.set(Calendar.MILLISECOND, 0)
            val start = today.timeInMillis
            today.add(Calendar.DAY_OF_YEAR, 1)
            val totals = LongArray(4)
            db.openHelper.readableDatabase.query(
                "SELECT zone, SUM(durationMs) FROM posture_records WHERE userId=? AND timestampMs>=? AND timestampMs<? GROUP BY zone",
                arrayOf(session.userId, start, today.timeInMillis),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    totals[when (cursor.getString(0)) { "SAFE" -> 0; "WARNING" -> 1; "DANGER" -> 2; else -> 3 }] = cursor.getLong(1)
                }
            }
            totals
        }
        val now = SystemClock.elapsedRealtime()
        val recent = latest?.takeIf { it.owner == session.userId && now - it.last < 6000 }
        val seconds = recent?.let { ((it.last - it.first) / 1000).coerceIn(0, 86400) } ?: 0L
        if (prefs.getString(PUBLISHER, null) != publisher) return
        val response = HeadUpApiClient.authenticatedService(app, session).publishLive(
            LivePulse(publisher, day, offset, recent != null || MonitoringSessionRecorder.activeMode() != null,
                seconds, times[0], times[1], times[2], times[3], recent?.reading),
        )
        if (response.code() == 409 && prefs.getString(PUBLISHER, null) == publisher) prefs.edit { remove(PUBLISHER) }
    }
}
