package com.google.mediapipe.examples.poselandmarker

import android.text.format.DateFormat
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.util.Date

private fun MainActivity.cloudAction(action: suspend () -> Unit) {
    val waiting = AlertDialog.Builder(this).setMessage(R.string.cloud_wait).setCancelable(false).show()
    lifecycleScope.launch {
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val message = when {
                error is CloudConflict || error is HttpException && error.code() == 409 -> R.string.cloud_conflict
                error is HttpException && error.code() == 403 -> R.string.cloud_verify
                error is CloudSignInRequired || error is HttpException && error.code() == 401 -> R.string.account_expired
                else -> R.string.cloud_error
            }
            Toast.makeText(this@cloudAction, message, Toast.LENGTH_LONG).show()
        } finally {
            if (!isDestroyed) waiting.dismiss()
        }
    }
}

internal fun MainActivity.showCloudSettings() {
    if (CloudSave.current(this) == null) {
        Toast.makeText(this, R.string.cloud_login, Toast.LENGTH_LONG).show()
        return
    }
    val sharing = LiveSharing.enabled(this)
    val live = if (sharing) R.string.cloud_stop else R.string.cloud_start
    AlertDialog.Builder(this).setTitle(R.string.cloud_settings)
        .setItems(arrayOf(getString(R.string.verify_email), getString(live), getString(R.string.cloud_save))) { _, i ->
            when (i) {
                0 -> showEmailVerification()
                1 -> AlertDialog.Builder(this).setTitle(live)
                    .setMessage(if (sharing) R.string.cloud_stop_notice else R.string.cloud_live_notice)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(live) { _, _ -> cloudAction {
                        LiveSharing.setEnabled(applicationContext, !sharing)
                        Toast.makeText(this, R.string.cloud_done, Toast.LENGTH_SHORT).show()
                    }}.show()
                2 -> showCloudSaveDialog()
            }
        }.show()
}

private fun MainActivity.showCloudSaveDialog() {
    val save = CloudSave.current(this) ?: return
    cloudAction {
        val status = save.status()
        val exists = status.revision != null
        val saved = Date(status.saved_ms)
        val text = if (!exists) getString(R.string.cloud_empty) else getString(R.string.cloud_latest,
            DateFormat.getMediumDateFormat(this).format(saved), DateFormat.getTimeFormat(this).format(saved),
            status.parts.filter { it.kind == "posture_records" }.sumOf { it.rows })
        val options = mutableListOf(R.string.cloud_upload,
            if (save.automatic) R.string.cloud_disable else R.string.cloud_auto)
        if (exists) options.addAll(listOf(R.string.cloud_restore, R.string.cloud_remove))
        AlertDialog.Builder(this).setTitle(text).setItems(options.map { getString(it) }.toTypedArray()) { _, index ->
            val option = options[index]
            val message = when (option) {
                R.string.cloud_restore -> R.string.cloud_restore_notice
                R.string.cloud_remove -> R.string.cloud_remove_notice
                R.string.cloud_disable -> R.string.cloud_disable_notice
                else -> R.string.cloud_notice
            }
            AlertDialog.Builder(this).setTitle(option).setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    cloudAction {
                        when (option) {
                            R.string.cloud_restore -> save.restore(status)
                            R.string.cloud_remove -> save.remove(status)
                            R.string.cloud_disable -> save.setAutomatic(false)
                            R.string.cloud_auto -> { save.upload(); save.setAutomatic(true) }
                            else -> save.upload()
                        }
                        Toast.makeText(this, R.string.cloud_done, Toast.LENGTH_SHORT).show()
                        if (option == R.string.cloud_restore) recreate()
                    }
                }.show()
        }.show()
    }
}
