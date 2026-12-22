package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

object HeadUpAuthStore {
    private const val PREFS_NAME = "headup_auth_store"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_DEVICE_USER_ID = "device_user_id"
    private const val KEY_SUBSCRIPTION_TIER = "subscription_tier"
    private const val KEY_ROLE = "role"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_FAMILY_ID = "family_id"
    private const val KEY_EXPIRES = "expires_at"
    private const val KEY_EMAIL = "email"
    private const val KEY_REFRESH = "refresh_token"
    private const val KEY_SERVER = "api_origin"
    private val renewalLock = Mutex()

    data class Session(val userId: String, val token: String)

    @Volatile private var cached: SharedPreferences? = null

    fun hasSession(context: Context) = prefs(context).contains(KEY_USER_ID)

    fun needsLogin(context: Context): Boolean = hasSession(context) &&
        currentUserId(context) != deviceUserId(context) && accessToken(context) == null

    fun session(context: Context): Session? = synchronized(HeadUpRepository) {
        val token = accessToken(context) ?: return null
        val id = prefs(context).getString(KEY_USER_ID, null) ?: return null
        Session(id, token)
    }

    fun expireIfCurrent(context: Context, token: String) = synchronized(HeadUpRepository) {
        val store = prefs(context)
        if (store.getString(KEY_ACCESS_TOKEN, null) == token) {
            store.edit { remove(KEY_ACCESS_TOKEN); remove(KEY_REFRESH) }
        }
    }

    fun saveSession(
        context: Context,
        accessToken: String,
        userId: String,
        subscriptionTier: String = "individual",
        role: String = "user",
        displayName: String? = null,
        familyId: String? = null,
        expiresIn: Int,
        email: String? = null,
        refreshToken: String? = null,
    ) = synchronized(HeadUpRepository) {
        require(accessToken.isNotBlank() && userId.isNotBlank() && expiresIn > 0)
        val store = HeadUpPrefs.encrypted(context, PREFS_NAME)
        cached = store
        store.edit {
            putString(KEY_ACCESS_TOKEN, accessToken)
            putString(KEY_SERVER, BuildConfig.HEADUP_API_BASE_URL)
            putNullable(KEY_REFRESH, refreshToken)
            putLong(KEY_EXPIRES, System.currentTimeMillis() + expiresIn * 1000L)
            putNullable(KEY_EMAIL, email)
            putString(KEY_USER_ID, userId)
            putString(KEY_SUBSCRIPTION_TIER, subscriptionTier)
            putString(KEY_ROLE, role)
            putNullable(KEY_DISPLAY_NAME, displayName)
            putNullable(KEY_FAMILY_ID, familyId)
        }
        HeadUpRepository.onAccountChanged(context)
    }

    fun updateAccountMetadata(
        context: Context,
        userId: String,
        subscriptionTier: String,
        role: String,
        displayName: String? = null,
        familyId: String? = null,
        email: String? = null,
    ) = synchronized(HeadUpRepository) {
        if (prefs(context).getString(KEY_USER_ID, null) != userId) return@synchronized
        prefs(context).edit {
            if (email != null) putString(KEY_EMAIL, email)
            putString(KEY_SUBSCRIPTION_TIER, subscriptionTier)
            putString(KEY_ROLE, role)
            putNullable(KEY_DISPLAY_NAME, displayName)
            putNullable(KEY_FAMILY_ID, familyId)
        }
    }

    fun startGuestSession(context: Context): String = synchronized(HeadUpRepository) {
        val guestId = getOrCreateDeviceUserId(context)
        prefs(context).edit {
            remove(KEY_ACCESS_TOKEN)
            remove(KEY_REFRESH)
            remove(KEY_EXPIRES)
            remove(KEY_EMAIL)
            putString(KEY_USER_ID, guestId)
            putString(KEY_SUBSCRIPTION_TIER, "guest")
            putString(KEY_ROLE, "guest")
            putString(KEY_DISPLAY_NAME, "Guest ${guestId.takeLast(6)}")
            remove(KEY_FAMILY_ID)
        }
        HeadUpRepository.onAccountChanged(context)
        guestId
    }

    fun clearSession(context: Context) = synchronized(HeadUpRepository) {
        prefs(context).edit {
            remove(KEY_REFRESH)
            remove(KEY_ACCESS_TOKEN)
            remove(KEY_EXPIRES)
            remove(KEY_EMAIL)
            remove(KEY_USER_ID)
            remove(KEY_SUBSCRIPTION_TIER)
            remove(KEY_ROLE)
            remove(KEY_DISPLAY_NAME)
            remove(KEY_FAMILY_ID)
        }
        HeadUpRepository.onAccountChanged(context)
    }

    private fun sameServer(store: SharedPreferences) =
        store.getString(KEY_SERVER, "http://127.0.0.1:8000/") == BuildConfig.HEADUP_API_BASE_URL

    internal fun grant(context: Context): String? =
        prefs(context).takeIf { sameServer(it) }?.getString(KEY_REFRESH, null)

    suspend fun freshSession(context: Context): Session? = renewalLock.withLock {
        val store = prefs(context)
        val current = session(context)
        val grant = grant(context) ?: return@withLock current
        if (current != null && store.getLong(KEY_EXPIRES, 0) > System.currentTimeMillis() + 90_000) {
            return@withLock current
        }
        val owner = store.getString(KEY_USER_ID, null) ?: return@withLock null
        val response = try {
            HeadUpApiClient.service.renewSession(Renewal(grant))
        } catch (_: java.io.IOException) {
            return@withLock current
        }
        synchronized(HeadUpRepository) {
            if (grant(context) != grant || store.getString(KEY_USER_ID, null) != owner) return@synchronized null
            val next = response.body()
            if (response.code() == 401) {
                store.edit { remove(KEY_REFRESH); remove(KEY_ACCESS_TOKEN) }
                return@synchronized null
            }
            if (next == null || next.userId != owner || next.refreshToken.isNullOrEmpty()) return@synchronized current
            store.edit {
                putString(KEY_ACCESS_TOKEN, next.accessToken)
                putString(KEY_REFRESH, next.refreshToken)
                putLong(KEY_EXPIRES, System.currentTimeMillis() + next.expiresIn * 1000L)
            }
            session(context)
        }
    }

    fun accessToken(context: Context): String? =
        prefs(context).let { store ->
            store.getString(KEY_ACCESS_TOKEN, null)?.takeIf {
                sameServer(store) && it.isNotBlank() && store.getLong(KEY_EXPIRES, Long.MAX_VALUE) > System.currentTimeMillis()
            }
        }

    fun email(context: Context): String? = prefs(context).getString(KEY_EMAIL, null)

    fun currentUserId(context: Context): String =
        prefs(context).getString(KEY_USER_ID, null) ?: getOrCreateDeviceUserId(context)

    fun deviceUserId(context: Context): String =
        getOrCreateDeviceUserId(context)

    fun isSignedIn(context: Context): Boolean =
        !accessToken(context).isNullOrBlank()

    fun userLabel(context: Context): String =
        displayName(context)?.takeIf { it.isNotBlank() }
            ?: email(context)
            ?: if (role(context) == "guest") "Guest ${getOrCreateDeviceUserId(context).takeLast(6)}" else currentUserId(context)

    fun subscriptionTier(context: Context): String =
        prefs(context).getString(KEY_SUBSCRIPTION_TIER, null) ?: if (isSignedIn(context)) "individual" else "guest"

    fun role(context: Context): String =
        prefs(context).getString(KEY_ROLE, null) ?: if (isSignedIn(context)) "user" else "guest"

    fun displayName(context: Context): String? =
        prefs(context).getString(KEY_DISPLAY_NAME, null)

    fun familyId(context: Context): String? =
        prefs(context).getString(KEY_FAMILY_ID, null)

    fun isFamilyPlan(context: Context): Boolean =
        subscriptionTier(context) == "family" && !familyId(context).isNullOrBlank()

    fun isFamilyManager(context: Context): Boolean =
        isFamilyPlan(context) && role(context) == "family_manager"

    @Synchronized private fun getOrCreateDeviceUserId(context: Context): String {
        val encryptedPrefs = prefs(context)
        encryptedPrefs.getString(KEY_DEVICE_USER_ID, null)?.let { return it }
        val id = "device-${UUID.randomUUID()}"
        encryptedPrefs.edit { putString(KEY_DEVICE_USER_ID, id) }
        return id
    }

    private fun prefs(context: Context): SharedPreferences =
        cached ?: synchronized(this) {
            cached ?: HeadUpPrefs.encryptedOrPrivate(context, PREFS_NAME).also { store ->
                if (store === HeadUpPrefs.legacyFallback(context, PREFS_NAME)) {
                    store.edit { remove(KEY_ACCESS_TOKEN); remove(KEY_REFRESH) }
                }
                cached = store
            }
        }

    private fun android.content.SharedPreferences.Editor.putNullable(key: String, value: String?) {
        if (value.isNullOrBlank()) remove(key) else putString(key, value)
    }
}
