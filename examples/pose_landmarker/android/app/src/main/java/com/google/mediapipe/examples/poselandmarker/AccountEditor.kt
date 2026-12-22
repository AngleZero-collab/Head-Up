package com.google.mediapipe.examples.poselandmarker

import android.os.Bundle
import android.util.Patterns
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.mediapipe.examples.poselandmarker.databinding.DialogEditAccountBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.HttpException

internal fun MainActivity.showAccountEditor() {
    val session = HeadUpAuthStore.session(this) ?: return showAccountDialog()
    val oldName = HeadUpAuthStore.displayName(this).orEmpty()
    val oldEmail = HeadUpAuthStore.email(this).orEmpty()
    val form = DialogEditAccountBinding.inflate(layoutInflater)
    form.nameInput.setText(oldName)
    form.emailInput.setText(oldEmail)
    val dialog = AlertDialog.Builder(this)
        .setTitle(R.string.account_edit)
        .setView(form.root)
        .setPositiveButton(R.string.save, null)
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    fun EditText.reject(message: Int) {
        requestFocus()
        error = getString(message)
    }
    save.setOnClickListener {
        val name = form.nameInput.text.toString().trim().takeIf { it != oldName }
        val email = form.emailInput.text.toString().trim().takeUnless { it.equals(oldEmail, true) }
        val current = form.currentInput.text.toString()
        val password = form.newInput.text.toString()
        val credentialsChanged = email != null || password.isNotEmpty()
        when {
            name != null && name.isBlank() -> return@setOnClickListener form.nameInput.reject(R.string.account_name_required)
            email != null && !Patterns.EMAIL_ADDRESS.matcher(email).matches() ->
                return@setOnClickListener form.emailInput.reject(R.string.login_invalid_email)
            credentialsChanged && current.isEmpty() ->
                return@setOnClickListener form.currentInput.reject(R.string.account_current_required)
            password.isNotEmpty() && (password.length !in 8..128 || password == current) ->
                return@setOnClickListener form.newInput.reject(R.string.account_password_rule)
            password != form.confirmInput.text.toString() ->
                return@setOnClickListener form.confirmInput.reject(R.string.account_mismatch)
            !credentialsChanged && name == null -> return@setOnClickListener dialog.dismiss()
        }
        save.isEnabled = false
        dialog.setCancelable(false)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
        lifecycleScope.launch {
            try {
                val changes = AccountChanges(name, email, current.takeIf { credentialsChanged }, password.ifEmpty { null })
                val api = HeadUpApiClient.authenticatedService(this@showAccountEditor, session)
                val user = try {
                    api.updateAccount(changes)
                } catch (error: HttpException) {
                    if (error.code() != 428 || email == null) throw error
                    confirmEmailChange(api, changes, email) ?: return@launch
                }
                if (HeadUpAuthStore.session(this@showAccountEditor) != session || user.id != session.userId) {
                    dialog.dismiss()
                    return@launch
                }
                dialog.dismiss()
                if (credentialsChanged) {
                    finishSession()
                    Toast.makeText(this@showAccountEditor, R.string.account_sign_in_again, Toast.LENGTH_LONG).show()
                } else {
                    HeadUpAuthStore.updateAccountMetadata(
                        this@showAccountEditor, user.id, user.subscriptionTier, user.role,
                        user.displayName, user.familyId, user.email,
                    )
                    supportFragmentManager.setFragmentResult("account_changed", Bundle())
                    Toast.makeText(this@showAccountEditor, R.string.account_saved, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val status = (error as? HttpException)?.code()
                when {
                    status == 401 || HeadUpAuthStore.needsLogin(this@showAccountEditor) -> {
                        dialog.dismiss()
                        showAccountDialog()
                    }
                    status == 403 -> form.currentInput.reject(R.string.account_password_wrong)
                    status == 409 -> form.emailInput.reject(R.string.register_email_exists)
                    else -> Toast.makeText(this@showAccountEditor, R.string.account_save_failed, Toast.LENGTH_LONG).show()
                }
            } finally {
                dialog.setCancelable(true)
                save.isEnabled = true
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
            }
        }
    }
}
