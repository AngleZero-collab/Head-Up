package com.google.mediapipe.examples.poselandmarker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.mediapipe.examples.poselandmarker.databinding.ActivityMainBinding
import com.google.mediapipe.examples.poselandmarker.fragment.PermissionsFragment

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    private var suppressBackgroundGuardResume = false
    private var pendingMonitorMode: MonitoringMode? = null
    private var pendingOverlayFeature: OverlayFeature? = null

    private enum class OverlayFeature {
        WARNING_FRAME,
        VISION_DRAGON,
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Toast.makeText(
                this,
                if (granted) R.string.notification_permission_granted else R.string.notification_permission_denied,
                Toast.LENGTH_SHORT,
            ).show()
            val requested = pendingMonitorMode
            pendingMonitorMode = null
            if (!BuildConfig.PLAY_OFFLINE) checkAndPromptOverlayPermission()
            else if (granted && requested != null) startMonitoringMode(requested)
            else if (!granted && requested != null) showNotificationSettings()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val restoringState = savedInstanceState != null
        if (restoringState) {
            // Recreated screens should be visible immediately, without the launch overlay.
            binding.splashOverlay.visibility = View.GONE
            resetDestinationAppearance()
        } else {
            playLaunchAnimation()
        }

        val navHost = supportFragmentManager
            .findFragmentById(R.id.fragment_container) as NavHostFragment
        navController = navHost.navController
        binding.navigation.setupWithNavController(navController)
        binding.navigation.setOnItemReselectedListener { }
        configureNavigationChrome(skipInitialAnimation = restoringState)

        binding.notificationButton.setOnClickListener { openNotificationControls() }
        binding.stopGuardButton.setOnClickListener { toggleBackgroundGuard() }
        binding.settingsButton.setOnClickListener { showSettingsDialog() }
        configurePressFeedback(binding.notificationButton, binding.stopGuardButton, binding.settingsButton)
        updateGuardButton()
        HeadUpRepository.observeState().observe(this) { updateGuardButton() }
        if (!BuildConfig.PLAY_OFFLINE) {
            PostureSyncScheduler.schedulePeriodic(this)
            initPermissionFlow()
        }
    }

    fun startHeadUpService(action: String = HeadUpService.ACTION_PAUSE_CAMERA) {
        if (HeadUpRepository.getMonitoringMode(this) == MonitoringMode.OFF) return
        if (!PermissionsFragment.hasPermissions(this)) return
        ContextCompat.startForegroundService(
            this,
            Intent(this, HeadUpService::class.java).setAction(action),
        )
    }

    fun shouldResumeBackgroundGuard(): Boolean =
        !suppressBackgroundGuardResume && HeadUpRepository.getMonitoringMode(this) != MonitoringMode.OFF

    private fun playLaunchAnimation() {
        binding.splashLogo.apply {
            alpha = 0f
            scaleX = 0.84f
            scaleY = 0.84f
            translationY = 24f
            animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(650L)
                .start()
        }
        binding.splashStatus.apply {
            alpha = 0f
            animate().alpha(1f).setStartDelay(280L).setDuration(400L).start()
        }
        binding.splashOverlay.postDelayed({
            binding.splashOverlay.animate()
                .alpha(0f)
                .setDuration(420L)
                .withEndAction { binding.splashOverlay.visibility = View.GONE }
                .start()
        }, 1_250L)
    }

    private fun showSettingsDialog() {
        if (BuildConfig.PLAY_OFFLINE) {
            val warning = if (HeadUpRepository.isWarningOverlayEnabled(this))
                R.string.settings_warning_overlay_on else R.string.settings_warning_overlay_off
            val pet = if (HeadUpRepository.isPetOverlayEnabled(this))
                R.string.settings_pet_overlay_on else R.string.settings_pet_overlay_off
            val entries = listOf<Pair<Int, () -> Unit>>(
                R.string.settings_language to ::showLanguagePicker,
                R.string.settings_monitoring_controls to ::showMonitoringControlsDialog,
                warning to ::toggleWarningOverlay,
                pet to ::togglePetOverlay,
                R.string.settings_calibration to ::navigateToCalibration,
                R.string.settings_data_management to ::showDataManagementDialog,
                R.string.play_privacy to ::showLocalPrivacy,
                R.string.settings_reset_data to ::confirmResetData,
            )
            AlertDialog.Builder(this).setTitle(R.string.settings_title)
                .setItems(entries.map { getString(it.first) }.toTypedArray()) { _, i -> entries[i].second() }
                .show()
            return
        }
        val items = arrayOf(
            getString(R.string.settings_account, HeadUpAuthStore.userLabel(this)),
            getString(R.string.settings_sync_now),
            getString(R.string.settings_language),
            getString(R.string.settings_monitoring_controls),
            getString(
                if (HeadUpRepository.isWarningOverlayEnabled(this)) {
                    R.string.settings_warning_overlay_on
                } else {
                    R.string.settings_warning_overlay_off
                },
            ),
            getString(
                if (HeadUpRepository.isPetOverlayEnabled(this)) {
                    R.string.settings_pet_overlay_on
                } else {
                    R.string.settings_pet_overlay_off
                },
            ),
            getString(R.string.settings_overlay_permission),
            getString(R.string.settings_calibration),
            getString(R.string.settings_data_management),
            getString(R.string.settings_logout),
            getString(R.string.settings_reset_data),
            getString(R.string.cloud_settings),
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_title)
            .setItems(items) { _, index ->
                when (index) {
                    0 -> showAccountDialog()
                    1 -> enqueueManualSync()
                    2 -> showLanguagePicker()
                    3 -> showMonitoringControlsDialog()
                    4 -> toggleWarningOverlay()
                    5 -> togglePetOverlay()
                    6 -> openOverlaySettingsIfNeeded()
                    7 -> navigateToCalibration()
                    8 -> showDataManagementDialog()
                    9 -> confirmLogout()
                    10 -> confirmResetData()
                    11 -> showCloudSettings()
                }
            }
            .show()
    }

    fun showAccountDialog() {
        val expired = HeadUpAuthStore.needsLogin(this)
        val guest = HeadUpAuthStore.role(this) == "guest"
        val canEdit = !guest && !expired
        val status = when {
            expired -> getString(R.string.account_expired)
            guest && !HeadUpAuthStore.isSignedIn(this) -> getString(R.string.account_quick_use_permission)
            guest -> getString(R.string.login_guest_synced)
            else -> HeadUpAuthStore.email(this).orEmpty()
        }
        AlertDialog.Builder(this)
            .setTitle(HeadUpAuthStore.userLabel(this))
            .setMessage(
                status + "\n\n" + getString(R.string.account_message, HeadUpAuthStore.currentUserId(this),
                    HeadUpAuthStore.role(this), HeadUpAuthStore.subscriptionTier(this)),
            )
            .setPositiveButton(if (canEdit) R.string.account_edit else R.string.account_switch) { _, _ ->
                if (canEdit) showAccountEditor() else finishSession()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.account_open_management) { _, _ ->
                binding.navigation.selectedItemId = R.id.stats_fragment
            }
            .show()
    }

    private fun enqueueManualSync() {
        if (!HeadUpAuthStore.isSignedIn(this)) {
            showAccountDialog()
            return
        }
        PostureSyncScheduler.enqueueOneTime(this)
        Toast.makeText(this, R.string.sync_queued, Toast.LENGTH_SHORT).show()
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle(R.string.logout_title)
            .setMessage(R.string.logout_message)
            .setPositiveButton(R.string.logout_confirm) { _, _ ->
                finishSession()
                Toast.makeText(this, R.string.logout_complete, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    internal fun finishSession() {
        LiveSharing.signOut(this)
        MonitoringSessionRecorder.stop(MonitoringMode.OFF)
        HeadUpRepository.stopMonitoring(this)
        suppressBackgroundGuardResume = true
        HeadUpRepository.setForegroundScanActive(this, false)
        stopService(Intent(this, HeadUpService::class.java))
        HeadUpAuthStore.clearSession(this)
        // Discard saved bottom-navigation stacks as well as the visible destination.
        for (index in 0 until binding.navigation.menu.size()) {
            navController.clearBackStack(binding.navigation.menu.getItem(index).itemId)
        }
        val options = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setPopUpTo(navController.graph.id, true)
            .build()
        navController.navigate(R.id.login_fragment, null, options)
    }

    private fun configureNavigationChrome(skipInitialAnimation: Boolean) {
        var initialDestination = true
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val showAppChrome = destination.id != R.id.login_fragment &&
                destination.id != R.id.permissions_fragment
            if (showAppChrome) {
                suppressBackgroundGuardResume = false
            }
            binding.headupTopBar.visibility = if (showAppChrome) View.VISIBLE else View.GONE
            binding.navigationShell.visibility = if (showAppChrome) View.VISIBLE else View.GONE
            if (initialDestination && skipInitialAnimation) {
                resetDestinationAppearance()
            } else if (showAppChrome) {
                animateDestinationChange()
            }
            initialDestination = false
            updateGuardButton()
        }
    }

    private fun resetDestinationAppearance() {
        binding.fragmentContainer.animate().cancel()
        binding.fragmentContainer.alpha = 1f
        binding.fragmentContainer.translationY = 0f
    }

    private fun animateDestinationChange() {
        binding.fragmentContainer.animate().cancel()
        binding.fragmentContainer.alpha = 0.88f
        binding.fragmentContainer.translationY = 8f
        binding.fragmentContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(180L)
            .start()
    }

    private fun configurePressFeedback(vararg views: View) {
        views.forEach { target ->
            target.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70L).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                }
                false
            }
        }
    }

    fun showLocalPrivacy() {
        AlertDialog.Builder(this).setTitle(R.string.play_privacy)
            .setMessage(R.string.play_privacy_body).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun toggleBackgroundGuard() {
        val enabled = HeadUpRepository.getMonitoringMode(this) != MonitoringMode.OFF
        if (enabled) {
            suppressBackgroundGuardResume = true
            startService(Intent(this, HeadUpService::class.java).setAction(HeadUpService.ACTION_STOP_MONITORING))
            Toast.makeText(this, R.string.guard_stopped, Toast.LENGTH_SHORT).show()
        } else {
            if (!PermissionsFragment.hasPermissions(this)) {
                navController.navigate(R.id.permissions_fragment)
                return
            }
            requestMonitoring(HeadUpRepository.getRequestedMonitoringMode(this))
        }
        updateGuardButton()
    }

    private fun requestMonitoring(mode: MonitoringMode) {
        if (!PermissionsFragment.hasPermissions(this)) {
            navController.navigate(R.id.permissions_fragment)
            return
        }
        if (!BuildConfig.PLAY_OFFLINE || HeadUpRepository.isMonitoringEnabled(this)) {
            startMonitoringMode(mode)
            return
        }
        AlertDialog.Builder(this).setTitle(R.string.play_guard_title)
            .setMessage(R.string.play_guard_body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.guard_start) { _, _ ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    pendingMonitorMode = mode
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else startMonitoringMode(mode)
            }.show()
    }

    private fun startMonitoringMode(mode: MonitoringMode) {
        if (!PermissionsFragment.hasPermissions(this)) return
        if (BuildConfig.PLAY_OFFLINE && !androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            showNotificationSettings()
            return
        }
        suppressBackgroundGuardResume = false
        HeadUpRepository.startMonitoring(this, mode)
        val guard = mode == MonitoringMode.GUARDING
        startHeadUpService(if (guard) HeadUpService.ACTION_START_GUARDING else HeadUpService.ACTION_START_OBSERVATION)
        Toast.makeText(this, if (guard) R.string.guard_started else R.string.observation_started, Toast.LENGTH_SHORT).show()
        updateGuardButton()
    }

    private fun showNotificationSettings() {
        AlertDialog.Builder(this).setMessage(R.string.play_notifications_needed)
            .setPositiveButton(R.string.settings_title) { _, _ -> openAppNotifications() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun togglePetOverlay() {
        val enabled = HeadUpRepository.isPetOverlayEnabled(this)
        HeadUpRepository.setPetOverlayEnabled(this, !enabled)
        if (enabled) {
            startHeadUpService(HeadUpService.ACTION_REFRESH_OVERLAYS)
            Toast.makeText(this, R.string.pet_overlay_disabled, Toast.LENGTH_SHORT).show()
        } else {
            if (!Settings.canDrawOverlays(this)) {
                pendingOverlayFeature = OverlayFeature.VISION_DRAGON
                openOverlaySettingsIfNeeded()
            } else {
                startHeadUpService(HeadUpService.ACTION_REFRESH_OVERLAYS)
                Toast.makeText(this, R.string.pet_overlay_enabled, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toggleWarningOverlay() {
        val enabled = HeadUpRepository.isWarningOverlayEnabled(this)
        HeadUpRepository.setWarningOverlayEnabled(this, !enabled)
        if (enabled) {
            startHeadUpService(HeadUpService.ACTION_REFRESH_OVERLAYS)
            Toast.makeText(this, R.string.warning_overlay_disabled, Toast.LENGTH_SHORT).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingOverlayFeature = OverlayFeature.WARNING_FRAME
            openOverlaySettingsIfNeeded()
            return
        }
        startHeadUpService(HeadUpService.ACTION_TEST_WARNING)
        Toast.makeText(this, R.string.warning_overlay_enabled, Toast.LENGTH_SHORT).show()
    }

    private fun updateGuardButton() {
        if (!::binding.isInitialized) return
        val mode = HeadUpRepository.getMonitoringMode(this)
        val enabled = mode != MonitoringMode.OFF
        binding.stopGuardButton.setImageResource(
            if (enabled) R.drawable.ic_stop_headup else R.drawable.ic_play_headup,
        )
        binding.stopGuardButton.contentDescription = getString(
            if (enabled) R.string.guard_stop else R.string.guard_start,
        )
        binding.monitoringModeStatus.setText(monitoringModeLabel(mode))
    }

    private fun monitoringModeLabel(mode: MonitoringMode): Int = when (mode) {
        MonitoringMode.OFF -> R.string.monitoring_status_off
        MonitoringMode.OBSERVATION -> R.string.monitoring_status_observation
        MonitoringMode.GUARDING -> R.string.monitoring_status_guarding
        MonitoringMode.PAUSED -> R.string.monitoring_status_paused
        MonitoringMode.CAMERA_UNAVAILABLE -> R.string.monitoring_status_camera_unavailable
        MonitoringMode.PERMISSION_REQUIRED -> R.string.monitoring_status_permission_required
        MonitoringMode.ERROR -> R.string.monitoring_status_error
    }

    private fun showMonitoringControlsDialog() {
        val content = layoutInflater.inflate(R.layout.dialog_monitoring_controls, null)
        val status = content.findViewById<TextView>(R.id.monitoring_status_text)
        val enabled = content.findViewById<MaterialSwitch>(R.id.monitoring_enabled_switch)
        val guarding = content.findViewById<MaterialSwitch>(R.id.guarding_mode_switch)
        val sound = content.findViewById<MaterialSwitch>(R.id.reminder_sound_switch)
        val vibration = content.findViewById<MaterialSwitch>(R.id.reminder_vibration_switch)
        val notification = content.findViewById<MaterialSwitch>(R.id.reminder_notification_switch)
        val frequency = content.findViewById<RadioGroup>(R.id.inference_frequency_group)
        val currentMode = HeadUpRepository.getMonitoringMode(this)
        val requestedMode = HeadUpRepository.getRequestedMonitoringMode(this)
        status.setText(monitoringModeLabel(currentMode))
        enabled.isChecked = currentMode != MonitoringMode.OFF
        guarding.isChecked = requestedMode == MonitoringMode.GUARDING
        sound.isChecked = HeadUpRepository.isAlarmEnabled(this)
        vibration.isChecked = HeadUpRepository.isReminderVibrationEnabled(this)
        notification.isChecked = HeadUpRepository.isReminderNotificationEnabled(this)
        frequency.check(
            when (HeadUpRepository.getTargetInferenceFps(this)) {
                in 1..3 -> R.id.inference_3_fps
                in 4..7 -> R.id.inference_5_fps
                else -> R.id.inference_10_fps
            },
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_monitoring_controls)
            .setView(content)
            .setPositiveButton(R.string.apply) { _, _ ->
                HeadUpRepository.setAlarmEnabled(this, sound.isChecked)
                HeadUpRepository.setReminderVibrationEnabled(this, vibration.isChecked)
                HeadUpRepository.setReminderNotificationEnabled(this, notification.isChecked)
                HeadUpRepository.setTargetInferenceFps(
                    this,
                    when (frequency.checkedRadioButtonId) {
                        R.id.inference_3_fps -> 3
                        R.id.inference_10_fps -> 10
                        else -> 5
                    },
                )
                if (!enabled.isChecked) {
                    if (currentMode != MonitoringMode.OFF) {
                        startService(
                            Intent(this, HeadUpService::class.java)
                                .setAction(HeadUpService.ACTION_STOP_MONITORING),
                        )
                    }
                } else {
                    val nextMode = if (guarding.isChecked) MonitoringMode.GUARDING else MonitoringMode.OBSERVATION
                    requestMonitoring(nextMode)
                }
                updateGuardButton()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showStorageError() {
        if (!isFinishing && !isDestroyed) {
            Toast.makeText(this, R.string.account_storage_error, Toast.LENGTH_LONG).show()
        }
    }

    private fun showDataManagementDialog() {
        HeadUpRepository.getRecordStats(this, ::showStorageError) { count, unsynced ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                AlertDialog.Builder(this)
                    .setTitle(R.string.data_management_title)
                    .setMessage(if (BuildConfig.PLAY_OFFLINE) getString(R.string.play_local_records, count)
                        else getString(R.string.data_management_message, count, unsynced))
                    .setPositiveButton(android.R.string.ok, null)
                    .apply {
                        if (!BuildConfig.PLAY_OFFLINE) setNegativeButton(R.string.share_records) { _, _ -> chooseSampleSharing() }
                    }
                    .setNeutralButton(R.string.export_csv) { _, _ -> exportDataToCsv() }
                    .show()
            }
        }
    }

    private fun exportDataToCsv() {
        HeadUpRepository.exportRecords(this, ::showStorageError) { file ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                try {
                    val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name))
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, getString(R.string.export_csv)))
                } catch (error: Exception) {
                    Toast.makeText(this, getString(R.string.export_failed, error.message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun navigateToCalibration() {
        HeadUpRepository.requestCalibration(this)
        binding.navigation.selectedItemId = R.id.camera_fragment
        Toast.makeText(this, R.string.calibration_prepare, Toast.LENGTH_LONG).show()
    }

    private fun confirmResetData() {
        AlertDialog.Builder(this)
            .setTitle(R.string.reset_data_title)
            .setMessage(R.string.reset_data_message)
            .setPositiveButton(R.string.reset_data_confirm) { _, _ ->
                MonitoringSessionRecorder.stop(MonitoringMode.OFF)
                stopService(Intent(this, HeadUpService::class.java))
                HeadUpRepository.stopMonitoring(this)
                HeadUpRepository.resetCurrentAccount(this) { success ->
                    if (success) {
                        updateGuardButton()
                        Toast.makeText(this, R.string.reset_data_complete, Toast.LENGTH_SHORT).show()
                    } else showStorageError()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showLanguagePicker() {
        val languageTags = arrayOf("en", "zh-TW")
        val labels = arrayOf(
            getString(R.string.language_english),
            getString(R.string.language_chinese),
        )
        val currentTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val selectedIndex = if (currentTag.startsWith("zh")) 1 else 0
        AlertDialog.Builder(this)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(labels, selectedIndex) { dialog, which ->
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(languageTags[which]),
                )
                dialog.dismiss()
            }
            .show()
    }

    private fun initPermissionFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermissionIfNeeded()
        } else {
            checkAndPromptOverlayPermission()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            checkAndPromptOverlayPermission()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.notification_permission_granted, Toast.LENGTH_SHORT).show()
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openNotificationControls() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        openAppNotifications()
    }

    private fun openAppNotifications() {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        val notifications = if (Build.VERSION.SDK_INT >= 26)
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        else details
        try {
            startActivity(notifications)
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(details)
        }
    }

    private fun checkAndPromptOverlayPermission() {
        if (Settings.canDrawOverlays(this)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.overlay_permission_title)
            .setMessage(R.string.overlay_permission_message)
            .setPositiveButton(R.string.overlay_permission_open) { _, _ -> openOverlaySettingsIfNeeded() }
            .setNegativeButton(R.string.overlay_permission_later, null)
            .show()
    }

    private fun openOverlaySettingsIfNeeded() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.overlay_permission_enabled, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            ),
        )
    }

    override fun onStart() {
        super.onStart()
        LiveSharing.attach(this)
    }

    override fun onStop() {
        LiveSharing.detach(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val requestedFeature = pendingOverlayFeature ?: return
        pendingOverlayFeature = null
        if (!Settings.canDrawOverlays(this)) {
            when (requestedFeature) {
                OverlayFeature.WARNING_FRAME -> HeadUpRepository.setWarningOverlayEnabled(this, false)
                OverlayFeature.VISION_DRAGON -> HeadUpRepository.setPetOverlayEnabled(this, false)
            }
            Toast.makeText(this, R.string.overlay_permission_required, Toast.LENGTH_SHORT).show()
            return
        }
        when (requestedFeature) {
            OverlayFeature.WARNING_FRAME -> {
                startHeadUpService(HeadUpService.ACTION_TEST_WARNING)
                Toast.makeText(this, R.string.warning_overlay_enabled, Toast.LENGTH_SHORT).show()
            }
            OverlayFeature.VISION_DRAGON -> {
                startHeadUpService(HeadUpService.ACTION_REFRESH_OVERLAYS)
                Toast.makeText(this, R.string.pet_overlay_enabled, Toast.LENGTH_SHORT).show()
            }
        }
    }

}
