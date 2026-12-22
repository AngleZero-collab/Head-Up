package com.google.mediapipe.examples.poselandmarker

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

data class SampleShare(val samples: List<SharedReading>, val confirmed: Boolean = true)

data class SharedReading(
    @SerializedName("sample_id") val sampleId: String,
    @SerializedName("timestamp_ms") val timestamp: Long,
    @SerializedName("offset_minutes") val offset: Int,
    @SerializedName("duration_ms") val duration: Long,
    val zone: String,
    val angle: Int,
    @SerializedName("raw_angle") val rawAngle: Float,
    @SerializedName("neck_flexion") val flexion: Int,
    @SerializedName("shoulder_balance") val shoulder: Int,
    @SerializedName("screen_distance_cm") val distance: Int?,
    val confidence: Float,
    @SerializedName("rapid_fall") val rapidFall: Boolean,
    val source: String,
)

internal fun PostureRecordEntity.toSharedReading(timeZone: TimeZone): SharedReading {
    // A retry has the same ID without sending a local database ID or device identifier.
    val key = UUID.nameUUIDFromBytes("$userId:$id:$timestampMs".toByteArray())
    return SharedReading(
        key.toString(), timestampMs, timeZone.getOffset(timestampMs) / 60000, durationMs,
        zone, angleDegrees, rawAngleDegrees, neckFlexionDegrees, shoulderBalanceDegrees,
        screenDistanceCm, landmarkConfidence, isRapidFall,
        if (source == "foreground" || source == "background") source else "other",
    )
}

private val shareLock = Mutex()

fun MainActivity.chooseSampleSharing() {
    val account = HeadUpAuthStore.session(this)
    if (account == null || HeadUpAuthStore.role(this) == "guest") {
        Toast.makeText(this, R.string.share_sign_in, Toast.LENGTH_LONG).show()
        return
    }
    val name = HeadUpAuthStore.userLabel(this)
    val choices = arrayOf(R.string.share_today, R.string.share_week, R.string.share_month,
        R.string.share_all, R.string.share_revoke).map { getString(it) }.toTypedArray()
    AlertDialog.Builder(this).setTitle(R.string.share_records)
        .setItems(choices) { _, index ->
            val remove = index == choices.lastIndex
            val message = if (remove) getString(R.string.share_revoke_confirm, name)
                else getString(R.string.share_confirm, name, choices[index])
            AlertDialog.Builder(this).setTitle(choices[index]).setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    shareOnce(account, listOf(1, 7, 30, null, null)[index], remove)
                }.show()
        }.show()
}

private fun MainActivity.shareOnce(account: HeadUpAuthStore.Session, days: Int?, remove: Boolean) {
    val context = applicationContext
    val now = System.currentTimeMillis()
    val timeZone = TimeZone.getDefault()
    val start = days?.let {
        Calendar.getInstance(timeZone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1 - it)
        }.timeInMillis
    } ?: Long.MIN_VALUE
    lifecycleScope.launch {
        Toast.makeText(context, R.string.share_busy, Toast.LENGTH_SHORT).show()
        if (!shareLock.tryLock()) return@launch
        try {
            val message = withContext(Dispatchers.IO) {
                val service = HeadUpApiClient.authenticatedService(context, account)
                if (remove) {
                    check(service.revokeSamples().isSuccessful)
                    return@withContext getString(R.string.share_removed)
                }
                val dao = PostureDatabase.getInstance(context).postureRecordDao()
                var timestamp = start
                var id = 0L
                var processed = 0
                var inserted = 0
                while (true) {
                    check(HeadUpAuthStore.session(context) == account)
                    val page = dao.exportPage(account.userId, timestamp, id).takeWhile { it.timestampMs <= now }
                    if (page.isEmpty()) break
                    inserted += service.shareSamples(SampleShare(page.map { it.toSharedReading(timeZone) })).inserted
                    processed += page.size
                    timestamp = page.last().timestampMs
                    id = page.last().id
                }
                getString(R.string.share_done, processed, inserted)
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            Toast.makeText(context, R.string.share_error, Toast.LENGTH_LONG).show()
        } finally {
            shareLock.unlock()
        }
    }
}
