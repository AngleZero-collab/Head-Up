package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object HeadUpPrefs {
    private const val TAG = "HeadUpPrefs"
    private const val FALLBACK_SUFFIX = "_private_fallback"
    private val stores = mutableMapOf<String, SharedPreferences>()

    @Synchronized
    fun encrypted(context: Context, prefsName: String): SharedPreferences =
        stores.getOrPut(prefsName) {
            val app = context.applicationContext
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app, prefsName, masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

    fun legacyFallback(context: Context, prefsName: String): SharedPreferences =
        context.applicationContext.getSharedPreferences("$prefsName$FALLBACK_SUFFIX", Context.MODE_PRIVATE)

    @Synchronized
    fun encryptedOrPrivate(context: Context, prefsName: String): SharedPreferences {
        return try {
            encrypted(context, prefsName)
        } catch (error: Exception) {
            Log.w(TAG, "Encrypted preferences unavailable; using private settings.", error)
            legacyFallback(context, prefsName)
        }
    }
}
