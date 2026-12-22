package com.google.mediapipe.examples.poselandmarker

import android.text.InputFilter
import android.text.InputType
import android.util.Patterns
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import retrofit2.HttpException
import kotlin.coroutines.resume

data class EmailStatus(val verified: Boolean, val available: Boolean)

data class MailTarget(
    val email: String? = null,
    @SerializedName("current_password") val currentPassword: String? = null,
)

data class VerificationCode(val code: String)
data class NewPassword(val email: String, val code: String, val password: String)

internal fun MainActivity.showPasswordRecovery(address: String, onReset: (String) -> Unit) {
    val service = HeadUpApiClient.service
    mailDialog(
        title = R.string.mail_forgot_password,
        address = address,
        reset = true,
        request = { service.requestRecovery(MailTarget(it)) },
        confirm = { email, code, password ->
            service.resetPassword(NewPassword(email, code, password))
            onReset(email)
            Toast.makeText(this, R.string.mail_new_password_saved, Toast.LENGTH_LONG).show()
        },
    )
}

internal fun MainActivity.showEmailVerification() {
    val session = HeadUpAuthStore.session(this)
    if (session == null || HeadUpAuthStore.role(this) == "guest") return showAccountDialog()
    val service = HeadUpApiClient.authenticatedService(this, session)
    lifecycleScope.launch {
        try {
            val status = service.emailStatus()
            if (isFinishing || isDestroyed) return@launch
            if (status.verified || !status.available) {
                Toast.makeText(this@showEmailVerification,
                    if (status.verified) R.string.mail_verified else R.string.mail_unavailable,
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            mailDialog(
                title = R.string.verify_email,
                address = HeadUpAuthStore.email(this@showEmailVerification).orEmpty(),
                request = { service.requestVerification(MailTarget()) },
                confirm = { _, code, _ ->
                    service.verifyEmail(VerificationCode(code))
                    Toast.makeText(this@showEmailVerification, R.string.mail_verified, Toast.LENGTH_LONG).show()
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Toast.makeText(this@showEmailVerification, mailError(error), Toast.LENGTH_LONG).show()
        }
    }
}

internal suspend fun MainActivity.confirmEmailChange(
    api: HeadUpApiService,
    changes: AccountChanges,
    email: String,
): UserResponse? = suspendCancellableCoroutine { continuation ->
    val dialog = mailDialog(
        title = R.string.mail_change_address,
        address = email,
        request = { api.requestVerification(MailTarget(email, changes.currentPassword)) },
        confirm = { _, code, _ ->
            val result = api.updateAccount(changes.copy(emailCode = code))
            if (continuation.isActive) continuation.resume(result)
        },
        closed = { if (continuation.isActive) continuation.resume(null) },
    )
    continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
}

private fun mailError(error: Exception): Int = when ((error as? HttpException)?.code()) {
    400, 422 -> R.string.mail_invalid_code
    401 -> R.string.account_expired
    403 -> R.string.account_password_wrong
    409 -> R.string.register_email_exists
    429 -> R.string.mail_wait
    503 -> R.string.mail_unavailable
    else -> R.string.mail_problem
}

private fun MainActivity.mailDialog(
    title: Int,
    address: String,
    reset: Boolean = false,
    request: suspend (String) -> Unit,
    confirm: suspend (String, String, String) -> Unit,
    closed: () -> Unit = {},
): AlertDialog {
    val gap = (resources.displayMetrics.density * 20).toInt()
    val group = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(gap, 0, gap, 0)
    }
    val content = ScrollView(this).apply { addView(group) }
    fun field(label: Int, type: Int, length: Int) = EditText(this).apply {
        setHint(label)
        inputType = type
        isSingleLine = true
        isSaveEnabled = false
        filters = arrayOf(InputFilter.LengthFilter(length))
        group.addView(this)
    }
    val email = field(R.string.login_email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 255)
    email.setText(address)
    email.isFocusable = reset
    val send = Button(this).apply {
        setText(R.string.mail_send)
        group.addView(this)
    }
    val info = TextView(this).apply {
        setText(if (reset) R.string.mail_recovery_hint else R.string.mail_verify_hint)
        accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        group.addView(this)
    }
    val code = field(R.string.mail_code, InputType.TYPE_CLASS_NUMBER, 8)
    val passwordType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    val password = if (reset) field(R.string.mail_new_password, passwordType, 128) else null
    val repeat = if (reset) field(R.string.mail_repeat_password, passwordType, 128) else null
    val dialog = AlertDialog.Builder(this)
        .setTitle(title)
        .setView(content)
        .setPositiveButton(if (reset) R.string.mail_reset else R.string.mail_verify, null)
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    var job: Job? = null
    dialog.setOnDismissListener {
        job?.cancel()
        closed()
    }
    fun submit(sending: Boolean) {
        val recipient = email.text.toString().trim()
        val digits = code.text.toString()
        val newPassword = password?.text?.toString().orEmpty()
        when {
            reset && !Patterns.EMAIL_ADDRESS.matcher(recipient).matches() ->
                return info.setText(R.string.login_invalid_email)
            !sending && !digits.matches(Regex("[0-9]{8}")) ->
                return info.setText(R.string.mail_invalid_code)
            !sending && reset && newPassword.length !in 8..128 ->
                return info.setText(R.string.login_invalid_password)
            !sending && reset && newPassword != repeat?.text.toString() ->
                return info.setText(R.string.account_mismatch)
        }
        send.isEnabled = false
        save.isEnabled = false
        info.setText(R.string.login_connecting)
        job = lifecycleScope.launch {
            try {
                if (sending) {
                    request(recipient)
                    info.setText(if (reset) R.string.mail_recovery_hint else R.string.mail_sent)
                    code.requestFocus()
                } else {
                    confirm(recipient, digits, newPassword)
                    dialog.dismiss()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                info.setText(mailError(error))
            } finally {
                send.isEnabled = true
                save.isEnabled = true
            }
        }
    }
    send.setOnClickListener { submit(true) }
    save.setOnClickListener { submit(false) }
    return dialog
}
