package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.File
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

data class SaveStatus(val version: Int, val revision: String?, val saved_ms: Long, val parts: List<SavePart>)

internal class CloudConflict : Exception()
internal class CloudSignInRequired : Exception()

internal class CloudSave private constructor(
    private val app: Context, private val owner: String, private val prefs: SharedPreferences,
) {
    private fun ensureCurrent() {
        if (owner != HeadUpAuthStore.currentUserId(app) || HeadUpAuthStore.role(app) == "guest") {
            throw CloudSignInRequired()
        }
    }

    private suspend fun api(): HeadUpApiService {
        ensureCurrent()
        val session = HeadUpAuthStore.freshSession(app)?.takeIf { it.userId == owner } ?: throw CloudSignInRequired()
        return HeadUpApiClient.authenticatedService(app, session)
    }

    suspend fun status(): SaveStatus = api().backupHead().also {
        ensureCurrent()
        require(it.version == 1)
    }

    val automatic: Boolean get() = prefs.getBoolean(AUTO, false)
    private val jobName get() = "headup-private-backup-$owner"

    fun setAutomatic(enabled: Boolean) {
        ensureCurrent()
        prefs.edit().putBoolean(AUTO, enabled).apply()
        val manager = WorkManager.getInstance(app)
        if (!enabled) {
            manager.cancelUniqueWork(jobName)
            return
        }
        val request = PeriodicWorkRequestBuilder<CloudSaveWorker>(6, TimeUnit.HOURS)
            .setInputData(workDataOf("owner" to owner))
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(PostureSyncScheduler.syncNetworkType(
                    BuildConfig.DEBUG, BuildConfig.HEADUP_API_BASE_URL))
                .setRequiresBatteryNotLow(true).build())
            .build()
        manager.enqueueUniquePeriodicWork(jobName, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    suspend fun upload(auto: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (auto && !automatic) return@withLock
            val service = api()
            val current = service.backupHead()
            ensureCurrent()
            if (current.version != 1 || current.revision != prefs.getString(REVISION, null)) {
                throw CloudConflict()
            }
            val known = current.parts.mapTo(hashSetOf()) { it.digest }
            val parts = mutableListOf<SavePart>()
            val progress = CloudArchive.progress(prefs.all)
            val db = PostureDatabase.getInstance(app).openHelper.readableDatabase
            CloudArchive.snapshot(db, owner, progress) { part, bytes ->
                ensureCurrent()
                if (auto && !automatic) throw CancellationException()
                if (part.digest !in known) {
                    service.uploadBackupPart(part.digest, bytes.toRequestBody("application/octet-stream".toMediaType()))
                }
                parts.add(part)
            }
            ensureCurrent()
            if (auto && !automatic) return@withLock
            if (parts != current.parts) {
                val saved = service.publishBackup(SaveManifest(1, current.revision, parts))
                check(prefs.edit().putString(REVISION, saved.revision).commit())
            }
        }
    }

    suspend fun remove(expected: SaveStatus) = withContext(Dispatchers.IO) {
        lock.withLock {
            val service = api()
            setAutomatic(false)
            service.removeBackup(expected.revision)
            prefs.edit().remove(REVISION).apply()
        }
    }

    suspend fun restore(expected: SaveStatus) = withContext(Dispatchers.IO) {
        lock.withLock {
            val service = api()
            require(expected.version == 1 && expected.revision != null && expected.parts.count { it.kind == "progress" } == 1)
            val room = PostureDatabase.getInstance(app)
            // Never keep a plaintext copy while downloading, or hold a DB transaction across a network call.
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val staged = mutableListOf<Pair<SavePart,File>>()
            try {
                var progress: JsonObject? = null
                for (part in expected.parts) {
                    ensureCurrent()
                    require(part.digest.matches(Regex("[a-f0-9]{64}")))
                    val bytes = service.readBackupPart(part.digest).use { it.bytes() }
                    require(bytes.size <= 1024 * 1024 && CloudArchive.digest(bytes) == part.digest)
                    if (part.kind == "progress") {
                        progress = CloudArchive.decode(part, bytes).single().asJsonObject
                        continue
                    }
                    val local = File.createTempFile("cloud-save-", ".tmp", app.cacheDir)
                    staged.add(part to local)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    require(cipher.iv.size == 12)
                    local.writeBytes(cipher.iv + cipher.doFinal(bytes))
                }
                if (service.backupHead().revision != expected.revision) throw CloudConflict()
                ensureCurrent()
                val edit = CloudArchive.applyProgress(prefs, requireNotNull(progress))
                room.runInTransaction {
                    for ((part, file) in staged) {
                        ensureCurrent()
                        val blob = file.readBytes()
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
                        val bytes = cipher.doFinal(blob, 12, blob.size - 12)
                        CloudArchive.merge(room.openHelper.writableDatabase, owner, part.kind, CloudArchive.decode(part, bytes))
                    }
                }
                check(edit.putString(REVISION, expected.revision).commit())
                ensureCurrent()
                withContext(Dispatchers.Main) {
                    ensureCurrent()
                    HeadUpRepository.currentState(app)
                    HeadUpRepository.refreshDashboard(app)
                }
            } finally {
                for ((_, file) in staged) file.delete()
            }
        }
    }

    companion object {
        private const val AUTO = "cloud_backup_auto_v1"
        private const val REVISION = "cloud_backup_revision_v1"
        private val lock = Mutex()

        fun current(context: Context): CloudSave? = synchronized(HeadUpRepository) {
            if (!HeadUpAuthStore.hasSession(context) || HeadUpAuthStore.role(context) == "guest") return null
            CloudSave(context.applicationContext, HeadUpAuthStore.currentUserId(context), HeadUpRepository.getPrefs(context))
        }

        fun preserveHistory(context: Context, owner: String): Boolean = synchronized(HeadUpRepository) {
            if (HeadUpAuthStore.currentUserId(context) != owner) return true
            val prefs = HeadUpRepository.getPrefs(context)
            prefs.contains(REVISION) || prefs.getBoolean(AUTO, false)
        }
    }
}

class CloudSaveWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val current = CloudSave.current(applicationContext) ?: return Result.success()
        if (!current.automatic || inputData.getString("owner") != HeadUpAuthStore.currentUserId(applicationContext)) {
            return Result.success()
        }
        return try {
            current.upload(auto = true)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: CloudConflict) {
            current.setAutomatic(false)
            Result.failure()
        } catch (http: HttpException) {
            if (http.code() == 409) current.setAutomatic(false)
            if (http.code() >= 500 || http.code() == 429) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
