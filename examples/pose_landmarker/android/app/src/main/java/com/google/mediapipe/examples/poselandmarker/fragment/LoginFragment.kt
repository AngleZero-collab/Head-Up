package com.google.mediapipe.examples.poselandmarker.fragment

import android.os.Bundle
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.mediapipe.examples.poselandmarker.FamilyJoinRequest
import com.google.mediapipe.examples.poselandmarker.BuildConfig
import com.google.mediapipe.examples.poselandmarker.GuestLoginRequest
import com.google.mediapipe.examples.poselandmarker.HeadUpApiClient
import com.google.mediapipe.examples.poselandmarker.HeadUpAuthStore
import com.google.mediapipe.examples.poselandmarker.MainActivity
import com.google.mediapipe.examples.poselandmarker.showPasswordRecovery
import com.google.mediapipe.examples.poselandmarker.PostureSyncScheduler
import com.google.mediapipe.examples.poselandmarker.R
import com.google.mediapipe.examples.poselandmarker.RegisterRequest
import com.google.mediapipe.examples.poselandmarker.databinding.FragmentLoginBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LoginFragment : Fragment() {
    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        if (BuildConfig.PLAY_OFFLINE) return View(requireContext())
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (BuildConfig.PLAY_OFFLINE) {
            if (!HeadUpAuthStore.hasSession(requireContext())) {
                HeadUpAuthStore.startGuestSession(requireContext())
            }
            navigateToNext()
            return
        }
        if (HeadUpAuthStore.isSignedIn(requireContext())) {
            navigateToNext()
            return
        }
        if (HeadUpAuthStore.needsLogin(requireContext())) {
            binding.emailInput.setText(HeadUpAuthStore.email(requireContext()))
            binding.loginHint.setText(R.string.account_expired)
            if (HeadUpAuthStore.grant(requireContext()) != null) {
                setAuthButtonsEnabled(false)
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        if (HeadUpAuthStore.freshSession(requireContext()) != null) navigateToNext()
                    } finally {
                        setAuthButtonsEnabled(true)
                    }
                }
            }
        }

        binding.guestButton.setOnClickListener {
            startGuest()
        }
        binding.quickUseButton.setOnClickListener {
            startQuickUse()
        }
        binding.loginButton.setOnClickListener {
            val email = binding.emailInput.text.toString().trim()
            val password = binding.passwordInput.text.toString()
            if (!validateInput(email, password)) return@setOnClickListener
            login(email, password)
        }
        binding.registerButton.setOnClickListener {
            val email = binding.emailInput.text.toString().trim()
            val password = binding.passwordInput.text.toString()
            if (!validateInput(email, password)) return@setOnClickListener
            showRegistrationPlanDialog(email, password)
        }
        binding.recoveryButton.setOnClickListener {
            (activity as? MainActivity)?.showPasswordRecovery(binding.emailInput.text.toString().trim()) { address ->
                _binding?.emailInput?.setText(address)
                _binding?.passwordInput?.text?.clear()
            }
        }
    }

    private fun validateInput(email: String, password: String): Boolean {
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            Toast.makeText(requireContext(), R.string.login_invalid_email, Toast.LENGTH_SHORT).show()
            return false
        }
        if (password.length !in 8..128) {
            Toast.makeText(requireContext(), R.string.login_invalid_password, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun login(email: String, password: String) {
        setAuthButtonsEnabled(false)
        binding.loginButton.setText(R.string.login_connecting)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val token = HeadUpApiClient.service.login(email, password)
                saveToken(token, email)
                Toast.makeText(requireContext(), R.string.login_success, Toast.LENGTH_SHORT).show()
                navigateToNext()
            } catch (error: CancellationException) {
                throw error
            } catch (error: HttpException) {
                val message = if (error.code() == 401) {
                    getString(R.string.login_bad_credentials)
                } else {
                    getString(R.string.login_failed, "HTTP ${error.code()}")
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            } catch (error: ConnectException) {
                Toast.makeText(requireContext(), R.string.login_backend_unavailable, Toast.LENGTH_LONG).show()
            } catch (error: SocketTimeoutException) {
                Toast.makeText(requireContext(), R.string.login_backend_unavailable, Toast.LENGTH_LONG).show()
            } catch (error: UnknownHostException) {
                Toast.makeText(requireContext(), R.string.login_backend_unavailable, Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                Toast.makeText(requireContext(), getString(R.string.login_failed, error.message), Toast.LENGTH_LONG).show()
            } finally {
                setAuthButtonsEnabled(true)
                _binding?.loginButton?.setText(R.string.login_button)
            }
        }
    }

    private fun startQuickUse() {
        setAuthButtonsEnabled(false)
        val appContext = requireContext().applicationContext
        HeadUpAuthStore.startGuestSession(appContext)
        Toast.makeText(requireContext(), R.string.login_quick_use_started, Toast.LENGTH_LONG).show()
        navigateToNext()
    }

    private fun startGuest() {
        setAuthButtonsEnabled(false)
        binding.guestButton.setText(R.string.guest_connecting)
        viewLifecycleOwner.lifecycleScope.launch {
            val appContext = requireContext().applicationContext
            try {
                val token = HeadUpApiClient.service.guest(
                    GuestLoginRequest(HeadUpAuthStore.deviceUserId(appContext)),
                )
                saveToken(token)
                Toast.makeText(requireContext(), R.string.login_guest_synced, Toast.LENGTH_SHORT).show()
                navigateToNext()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                HeadUpAuthStore.startGuestSession(appContext)
                val message = when (error) {
                    is ConnectException, is SocketTimeoutException, is UnknownHostException ->
                        R.string.login_guest_offline_backend_unavailable
                    else -> R.string.login_guest_offline_started
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                navigateToNext()
            } finally {
                setAuthButtonsEnabled(true)
                _binding?.guestButton?.setText(R.string.login_guest)
            }
        }
    }

    private fun showRegistrationPlanDialog(email: String, password: String) {
        val context = requireContext()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 8, 32, 0)
        }
        val displayNameInput = EditText(context).apply {
            hint = getString(R.string.register_display_name)
            setSingleLine(true)
        }
        val familyNameInput = EditText(context).apply {
            hint = getString(R.string.register_family_name)
            setSingleLine(true)
            visibility = View.GONE
        }
        val inviteCodeInput = EditText(context).apply {
            hint = getString(R.string.register_invite_code)
            setSingleLine(true)
            visibility = View.GONE
        }
        val individualId = View.generateViewId()
        val managerId = View.generateViewId()
        val memberId = View.generateViewId()
        val planGroup = RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
            addView(RadioButton(context).apply {
                id = individualId
                setText(R.string.plan_individual)
                isChecked = true
            })
            addView(RadioButton(context).apply {
                id = managerId
                setText(R.string.plan_family_manager)
            })
            addView(RadioButton(context).apply {
                id = memberId
                setText(R.string.plan_family_member)
            })
        }
        planGroup.setOnCheckedChangeListener { _, checkedId ->
            familyNameInput.visibility = if (checkedId == managerId) View.VISIBLE else View.GONE
            inviteCodeInput.visibility = if (checkedId == memberId) View.VISIBLE else View.GONE
        }

        container.addView(displayNameInput)
        container.addView(planGroup)
        container.addView(familyNameInput)
        container.addView(inviteCodeInput)

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.register_plan_title)
            .setView(container)
            .setPositiveButton(R.string.register_button, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val displayName = displayNameInput.text.toString().trim().takeIf { it.isNotBlank() }
                val familyName = familyNameInput.text.toString().trim().takeIf { it.isNotBlank() }
                val inviteCode = inviteCodeInput.text.toString().trim().takeIf { it.isNotBlank() }
                when (planGroup.checkedRadioButtonId) {
                    managerId -> {
                        dialog.dismiss()
                        register(email, password, displayName, "family", familyName, null)
                    }
                    memberId -> {
                        if (inviteCode == null) {
                            Toast.makeText(context, R.string.register_invite_required, Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        register(email, password, displayName, "individual", null, inviteCode)
                    }
                    else -> {
                        dialog.dismiss()
                        register(email, password, displayName, "individual", null, null)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun register(
        email: String,
        password: String,
        displayName: String?,
        subscriptionTier: String,
        familyName: String?,
        inviteCode: String?,
    ) {
        setAuthButtonsEnabled(false)
        binding.registerButton.setText(R.string.register_connecting)
        viewLifecycleOwner.lifecycleScope.launch {
            val appContext = requireContext().applicationContext
            try {
                val response = HeadUpApiClient.service.register(
                    RegisterRequest(
                        email = email,
                        password = password,
                        displayName = displayName,
                        subscriptionTier = subscriptionTier,
                        familyName = familyName,
                    ),
                )
                if (!response.isSuccessful) {
                    val message = if (response.code() == 409) {
                        getString(R.string.register_email_exists)
                    } else {
                        getString(R.string.register_failed, "HTTP ${response.code()}")
                    }
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val token = HeadUpApiClient.service.login(email, password)
                saveToken(token, email)
                if (!inviteCode.isNullOrBlank()) {
                    try {
                        val account = HeadUpApiClient.authenticatedService(appContext).joinFamily(
                            FamilyJoinRequest(inviteCode = inviteCode, displayName = displayName),
                        )
                        saveFamilyAccount(account)
                        Toast.makeText(requireContext(), R.string.family_join_success, Toast.LENGTH_SHORT).show()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        Toast.makeText(requireContext(), R.string.account_invite_retry, Toast.LENGTH_LONG).show()
                        navigateToNext()
                        return@launch
                    }
                }
                Toast.makeText(requireContext(), R.string.mail_verify_after_register, Toast.LENGTH_LONG).show()
                navigateToNext()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = when (error) {
                    is ConnectException, is SocketTimeoutException, is UnknownHostException ->
                        getString(R.string.login_backend_unavailable)
                    else -> getString(R.string.register_failed, error.message)
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            } finally {
                setAuthButtonsEnabled(true)
                _binding?.registerButton?.setText(R.string.register_button)
            }
        }
    }

    private fun saveToken(token: com.google.mediapipe.examples.poselandmarker.TokenResponse, email: String? = null) {
        HeadUpAuthStore.saveSession(
            requireContext(),
            token.accessToken,
            token.userId,
            token.subscriptionTier,
            token.role,
            token.displayName,
            token.familyId,
            token.expiresIn,
            email,
            token.refreshToken,
        )
        PostureSyncScheduler.enqueueOneTime(requireContext())
    }

    private fun saveFamilyAccount(account: com.google.mediapipe.examples.poselandmarker.FamilyAccountResponse) {
        HeadUpAuthStore.updateAccountMetadata(
            requireContext(),
            account.currentUser.id,
            account.currentUser.subscriptionTier,
            account.currentUser.role,
            account.currentUser.displayName,
            account.currentUser.familyId,
        )
    }

    private fun setAuthButtonsEnabled(enabled: Boolean) {
        _binding?.loginButton?.isEnabled = enabled
        _binding?.recoveryButton?.isEnabled = enabled
        _binding?.registerButton?.isEnabled = enabled
        _binding?.quickUseButton?.isEnabled = enabled
        _binding?.guestButton?.isEnabled = enabled
    }

    private fun navigateToNext() {
        val navController = findNavController()
        if (navController.currentDestination?.id == R.id.login_fragment) {
            navController.navigate(R.id.action_login_to_permissions)
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
