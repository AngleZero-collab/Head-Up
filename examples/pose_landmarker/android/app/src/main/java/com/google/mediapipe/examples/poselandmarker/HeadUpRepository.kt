package com.google.mediapipe.examples.poselandmarker

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToLong

object HeadUpRepository {
    private const val HEAD_ORIENTATION_CALIBRATION_VERSION = 6
    private const val POSTURE_CALIBRATION_VERSION = 2
    private const val TAG = "HeadUpRepository"
    private const val PREFS_NAME = "headup_secure_prefs"
    private const val KEY_GOOD_SECONDS = "good_seconds"
    private const val KEY_WARNING_SECONDS = "warning_seconds"
    private const val KEY_DANGER_SECONDS = "danger_seconds"
    private const val KEY_EYE_REST_COUNT = "eye_rest_count"
    private const val KEY_CONSECUTIVE_DAYS = "consecutive_days"
    private const val KEY_DRAGON_ENERGY = "dragon_energy"
    private const val KEY_DRAGON_LEVEL = "dragon_level"
    private const val KEY_DRAGON_BOND = "dragon_bond"
    // Keep the original preference value so existing installs retain their selected pet.
    private const val KEY_SELECTED_PET = "selected_dragon"
    private const val KEY_COINS = "coins"
    private const val KEY_LAST_UPDATED = "last_updated"
    private const val KEY_STATE_DAY = "state_day"
    private const val KEY_CALIBRATION_ANGLE = "calibration_angle"
    private const val KEY_CALIBRATION_RATIO = "calibration_ratio"
    private const val KEY_CALIBRATION_SHOULDER = "calibration_shoulder"
    private const val KEY_CALIBRATION_EYE_DISTANCE = "calibration_eye_distance"
    private const val KEY_CALIBRATION_DISTANCE_K = "calibration_distance_k"
    private const val KEY_CALIBRATION_TIME = "calibration_time"
    private const val KEY_FOREGROUND_SCAN_ACTIVE = "foreground_scan_active"
    private const val KEY_OWNED_ITEMS = "owned_items"
    private const val KEY_EQUIPPED_ITEMS = "equipped_items"
    private const val KEY_CLAIMED_TASKS = "claimed_tasks"
    private const val KEY_ALARM_ENABLED = "alarm_enabled"
    private const val KEY_BACKGROUND_GUARD_ENABLED = "background_guard_enabled"
    private const val KEY_MONITORING_MODE = "monitoring_mode"
    private const val KEY_REQUESTED_MONITORING_MODE = "requested_monitoring_mode"
    private const val KEY_REMINDER_VIBRATION_ENABLED = "reminder_vibration_enabled"
    private const val KEY_REMINDER_NOTIFICATION_ENABLED = "reminder_notification_enabled"
    private const val KEY_TARGET_INFERENCE_FPS = "target_inference_fps"
    private const val KEY_LEADERBOARD_OPT_IN = "leaderboard_opt_in"
    private const val KEY_WARNING_OVERLAY_ENABLED = "warning_overlay_enabled"
    private const val KEY_PET_OVERLAY_ENABLED = "pet_overlay_enabled"
    private const val KEY_POSE_CONNECTIONS_ENABLED = "pose_connections_enabled"
    private const val KEY_CALIBRATION_REQUESTED = "calibration_requested"
    private const val KEY_SELECTED_MODEL = "selected_model"
    private const val KEY_SELECTED_DELEGATE = "selected_delegate"
    private const val RECORD_INTERVAL_MS = 1_000L
    private const val MAX_RECORD_INTERVAL_MS = 2_000L
    private const val UI_METRICS_INTERVAL_MS = 125L
    private const val HISTORY_RETENTION_DAYS = 90

    private val stateLiveData = MutableLiveData(HeadUpUiState())
    private val dashboardLiveData = MutableLiveData(PostureDashboard())
    private val databaseExecutor = Executors.newSingleThreadExecutor()
    private var lastDashboardRefreshMs = 0L
    private var lastUiMetricsDispatchMs = 0L
    private val mainThread by lazy { Handler(Looper.getMainLooper()) }
    private val databaseError = MutableLiveData(false)
    fun observeDatabaseError(): LiveData<Boolean> = databaseError
    @Volatile private var sharedPrefs: SharedPreferences? = null
    @Volatile private var postureAlertActive = false

    fun observeState(): LiveData<HeadUpUiState> = stateLiveData

    fun observeDashboard(): LiveData<PostureDashboard> = dashboardLiveData

    // Called under the same lock as recordMetrics so a sample cannot span two logins.
    @Synchronized
    fun onAccountChanged(context: Context) {
        sharedPrefs = null
        lastDashboardRefreshMs = 0
        lastUiMetricsDispatchMs = 0
        postureAlertActive = false
        PostureAnalyzer.resetSmoothing()
        val initial = if (HeadUpAuthStore.hasSession(context)) {
            loadState(context).copy(metrics = PostureAnalyzer.defaultMetrics())
        } else HeadUpUiState()
        // Replace both visible and pending values from the previous account.
        stateLiveData.value = initial
        stateLiveData.postValue(initial)
        dashboardLiveData.value = PostureDashboard()
        databaseError.value = false
    }

    @Synchronized
    fun currentState(context: Context): HeadUpUiState =
        loadState(context).also { stateLiveData.postValue(it) }

    @Synchronized
    fun setPostureAlertActive(context: Context, active: Boolean) {
        if (postureAlertActive == active && stateLiveData.value?.isPostureAlertActive == active) return
        postureAlertActive = active
        val next = (stateLiveData.value ?: loadState(context)).copy(isPostureAlertActive = active)
        if (Looper.myLooper() == Looper.getMainLooper()) stateLiveData.value = next
        else stateLiveData.postValue(next)
    }

    fun setCalibration(context: Context, profile: CalibrationProfile) {
        getPrefs(context).edit {
            putFloat(KEY_CALIBRATION_ANGLE, profile.angleDegrees)
            putFloat(KEY_CALIBRATION_RATIO, profile.postureRatio)
            putFloat(KEY_CALIBRATION_SHOULDER, profile.shoulderWidth)
            profile.eyeDistancePixels?.let { putFloat(KEY_CALIBRATION_EYE_DISTANCE, it) }
                ?: remove(KEY_CALIBRATION_EYE_DISTANCE)
            profile.distanceConstantK?.let { putFloat(KEY_CALIBRATION_DISTANCE_K, it) }
                ?: remove(KEY_CALIBRATION_DISTANCE_K)
            profile.headLateralDegrees?.let { putFloat("calibration_head_lateral", it) }
                ?: remove("calibration_head_lateral")
            profile.headYawDegrees?.let { putFloat("calibration_head_yaw", it) }
                ?: remove("calibration_head_yaw")
            profile.headPitchDegrees?.let { putFloat("calibration_head_pitch", it) }
                ?: remove("calibration_head_pitch")
            profile.deviceTiltDegrees?.let { putFloat("calibration_device_tilt", it) }
                ?: remove("calibration_device_tilt")
            profile.headRollDegrees?.let { putFloat("calibration_head_roll", it) } ?: remove("calibration_head_roll")
            profile.lowerFaceRatio?.let { putFloat("calibration_face_ratio", it) } ?: remove("calibration_face_ratio")
            putBoolean("calibration_device_flat", profile.deviceWasFlat)
            putInt("calibration_head_orientation_version", HEAD_ORIENTATION_CALIBRATION_VERSION)
            putInt("calibration_posture_version", POSTURE_CALIBRATION_VERSION)
            putLong(KEY_CALIBRATION_TIME, profile.calibratedAtMs)
        }
        PostureAnalyzer.resetSmoothing()
        currentState(context)
    }

    fun getCalibration(context: Context): CalibrationProfile? {
        val prefs = getPrefs(context)
        if (!prefs.contains(KEY_CALIBRATION_ANGLE)) return null
        if (prefs.getInt("calibration_posture_version", 0) != POSTURE_CALIBRATION_VERSION) return null
        // The original forward-head calibration remains valid when only the optional
        // orientation algorithm changes. Gate the new fields separately so a version bump
        // cannot make a correct neutral pose compare against an artificial zero baseline.
        val hasCurrentOrientationCalibration =
            prefs.getInt("calibration_head_orientation_version", 0) ==
                HEAD_ORIENTATION_CALIBRATION_VERSION
        return CalibrationProfile(
            angleDegrees = prefs.getFloat(KEY_CALIBRATION_ANGLE, 0f),
            postureRatio = prefs.getFloat(KEY_CALIBRATION_RATIO, 0f),
            shoulderWidth = prefs.getFloat(KEY_CALIBRATION_SHOULDER, 0f),
            eyeDistancePixels = prefs.getFloat(KEY_CALIBRATION_EYE_DISTANCE, 0f)
                .takeIf { it > 0f },
            distanceConstantK = prefs.getFloat(KEY_CALIBRATION_DISTANCE_K, 0f)
                .takeIf { it > 0f },
            headLateralDegrees = if (hasCurrentOrientationCalibration) {
                prefs.getFloat("calibration_head_lateral", 0f)
            } else null,
            headYawDegrees = if (hasCurrentOrientationCalibration) {
                prefs.getFloat("calibration_head_yaw", 0f)
            } else null,
            headPitchDegrees = if (hasCurrentOrientationCalibration) {
                prefs.getFloat("calibration_head_pitch", 0f)
            } else null,
            deviceTiltDegrees = if (hasCurrentOrientationCalibration && prefs.contains("calibration_device_tilt")) {
                prefs.getFloat("calibration_device_tilt", 0f)
            } else null,
            deviceWasFlat = hasCurrentOrientationCalibration &&
                prefs.getBoolean("calibration_device_flat", false),
            headRollDegrees = if (hasCurrentOrientationCalibration && prefs.contains("calibration_head_roll")) prefs.getFloat("calibration_head_roll", 0f) else null,
            lowerFaceRatio = if (hasCurrentOrientationCalibration && prefs.contains("calibration_face_ratio")) prefs.getFloat("calibration_face_ratio", 0f) else null,
            calibratedAtMs = prefs.getLong(KEY_CALIBRATION_TIME, 0L),
        )
    }

    fun clearCalibration(context: Context) {
        getPrefs(context).edit {
            remove(KEY_CALIBRATION_ANGLE)
            remove(KEY_CALIBRATION_RATIO)
            remove(KEY_CALIBRATION_SHOULDER)
            remove(KEY_CALIBRATION_EYE_DISTANCE)
            remove(KEY_CALIBRATION_DISTANCE_K)
            remove("calibration_head_lateral")
            remove("calibration_head_yaw")
            remove("calibration_head_pitch")
            remove("calibration_head_orientation_version")
            remove("calibration_posture_version")
            remove(KEY_CALIBRATION_TIME)
        }
        PostureAnalyzer.resetSmoothing()
        currentState(context)
    }

    fun requestCalibration(context: Context) {
        getPrefs(context).edit { putBoolean(KEY_CALIBRATION_REQUESTED, true) }
    }

    fun consumeCalibrationRequest(context: Context): Boolean {
        val prefs = getPrefs(context)
        val requested = prefs.getBoolean(KEY_CALIBRATION_REQUESTED, false)
        if (requested) prefs.edit { putBoolean(KEY_CALIBRATION_REQUESTED, false) }
        return requested
    }

    @Synchronized
    fun recordMetrics(
        context: Context,
        metrics: PostureMetrics,
        source: String,
    ): HeadUpUiState {
        val appContext = context.applicationContext
        if (!HeadUpAuthStore.hasSession(appContext)) return HeadUpUiState()
        val previous = loadState(appContext)
        val now = metrics.timestampMs
        val elapsedMs = (now - previous.lastUpdatedMs).coerceIn(0L, MAX_RECORD_INTERVAL_MS)
        if (previous.lastUpdatedMs > 0L && elapsedMs < RECORD_INTERVAL_MS) {
            return previous.copy(metrics = metrics).also {
                val zoneChanged = metrics.zone != previous.metrics.zone
                if (zoneChanged || now - lastUiMetricsDispatchMs >= UI_METRICS_INTERVAL_MS) {
                    lastUiMetricsDispatchMs = now
                    stateLiveData.postValue(it)
                }
            }
        }

        val elapsedSeconds = (elapsedMs / 1_000f).roundToLong()
        val next = previous.copy(
            metrics = metrics,
            goodPostureSecondsToday = previous.goodPostureSecondsToday +
                if (metrics.zone == PostureZone.SAFE) elapsedSeconds else 0L,
            warningSecondsToday = previous.warningSecondsToday +
                if (metrics.zone == PostureZone.WARNING) elapsedSeconds else 0L,
            dangerSecondsToday = previous.dangerSecondsToday +
                if (metrics.zone == PostureZone.DANGER) elapsedSeconds else 0L,
            dragonEnergy = (previous.dragonEnergy +
                PetScoringPolicy.energyDelta(metrics.zone, elapsedSeconds)).coerceIn(0, 100),
            dragonLevel = previous.dragonLevel +
                if (previous.dragonEnergy < 100 && previous.dragonEnergy +
                    PetScoringPolicy.energyDelta(metrics.zone, elapsedSeconds) >= 100) 1 else 0,
            lastUpdatedMs = now,
        )
        saveState(appContext, next)
        lastUiMetricsDispatchMs = now
        stateLiveData.postValue(next)

        if (elapsedMs > 0L) {
            LiveSharing.onReading(HeadUpAuthStore.currentUserId(appContext), metrics)
            val record = PostureRecordEntity(
                userId = HeadUpAuthStore.currentUserId(appContext),
                timestampMs = now,
                durationMs = elapsedMs,
                angleDegrees = metrics.angleDegrees,
                rawAngleDegrees = metrics.rawAngleDegrees,
                neckFlexionDegrees = metrics.neckFlexionDegrees,
                shoulderBalanceDegrees = metrics.shoulderBalanceDegrees,
                screenDistanceCm = metrics.screenDistanceCm,
                landmarkConfidence = metrics.landmarkConfidence,
                zone = metrics.zone.name,
                source = source,
                isRapidFall = metrics.isRapidFall,
                isSynced = false,
            )
            executeDatabaseTask {
                val dao = PostureDatabase.getInstance(appContext).postureRecordDao()
                dao.insert(record)
                if (now - lastDashboardRefreshMs >= 5_000L) {
                    lastDashboardRefreshMs = now
                    refreshDashboardInternal(appContext, dao, record.userId)
                }
            }
        }
        return next
    }

    fun recordEyeRest(context: Context) {
        val state = loadState(context)
        val next = state.copy(eyeRestCountToday = state.eyeRestCountToday + 1)
        saveState(context, next)
        stateLiveData.postValue(next)
    }

    fun claimTask(context: Context, taskId: String): Boolean {
        val state = loadState(context)
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return false
        if (!task.isComplete || task.claimed) return false
        val next = state.copy(
            coins = state.coins + task.reward,
            claimedTasks = state.claimedTasks + taskId,
        )
        saveState(context, next)
        stateLiveData.postValue(next)
        return true
    }

    fun purchaseItem(context: Context, itemId: String): Boolean {
        val state = loadState(context)
        val item = state.shopItems.firstOrNull { it.id == itemId } ?: return false
        if (item.isOwned || state.coins < item.cost) return false
        val ownedItems = state.ownedShopItems + itemId
        val next = state.copy(
            coins = state.coins - item.cost,
            ownedShopItems = ownedItems,
            equippedShopItems = if (item.isEquippable) {
                nextEquippedItemsFor(state, item, forceEquip = true)
            } else {
                state.equippedShopItems
            },
        )
        saveState(context, next)
        stateLiveData.postValue(next)
        return true
    }

    fun equipItem(context: Context, itemId: String): Boolean {
        val state = loadState(context)
        val item = state.shopItems.firstOrNull { it.id == itemId } ?: return false
        if (!item.isOwned || !item.isEquippable) return false
        val next = state.copy(equippedShopItems = nextEquippedItemsFor(state, item, forceEquip = false))
        saveState(context, next)
        stateLiveData.postValue(next)
        return true
    }

    fun useShopItem(context: Context, itemId: String): Boolean {
        val state = loadState(context)
        val item = state.shopItems.firstOrNull { it.id == itemId } ?: return false
        if (!item.isOwned || (item.category != ShopItemCategory.CONSUMABLE && item.category != ShopItemCategory.VOUCHER)) {
            return false
        }
        val next = when (itemId) {
            "eye_time_ticket" -> state.copy(
                eyeRestCountToday = state.eyeRestCountToday + 1,
                dragonEnergy = (state.dragonEnergy + 8).coerceAtMost(100),
                dragonBond = (state.dragonBond + 4).coerceAtMost(999),
                ownedShopItems = state.ownedShopItems - itemId,
            )
            "voucher_711",
            "voucher_familymart",
            "voucher_pxmart" -> state.copy(
                dragonBond = (state.dragonBond + 2).coerceAtMost(999),
                ownedShopItems = state.ownedShopItems - itemId,
            )
            else -> state
        }
        saveState(context, next)
        stateLiveData.postValue(next)
        return true
    }

    private fun nextEquippedItemsFor(
        state: HeadUpUiState,
        item: ShopItem,
        forceEquip: Boolean,
    ): Set<String> {
        val shouldUnequip = !forceEquip && item.id in state.equippedShopItems
        if (shouldUnequip) return state.equippedShopItems - item.id
        val base = if (item.category == ShopItemCategory.BACKGROUND) {
            val backgroundIds = state.shopItems
                .filter { it.category == ShopItemCategory.BACKGROUND }
                .map { it.id }
                .toSet()
            state.equippedShopItems - backgroundIds
        } else {
            state.equippedShopItems
        }
        return base + item.id
    }

    fun selectPet(context: Context, petId: String): Boolean {
        if (VirtualPetCatalog.all.none { it.id == petId }) return false
        val state = loadState(context)
        val next = state.copy(selectedPetId = petId)
        saveState(context, next)
        stateLiveData.postValue(next)
        return true
    }

    fun interactWithPet(context: Context, interaction: PetInteraction): HeadUpUiState {
        val state = loadState(context)
        val previousBondLevel = state.dragonBond / 100
        val (energyDelta, bondDelta, coinDelta) = when (interaction) {
            PetInteraction.FEED -> Triple(16, 5, 0)
            PetInteraction.PLAY -> Triple(-6, 14, 2)
            PetInteraction.REST -> Triple(12, 7, 0)
        }
        val nextBond = (state.dragonBond + bondDelta).coerceIn(0, 999)
        val next = state.copy(
            dragonEnergy = (state.dragonEnergy + energyDelta).coerceIn(0, 100),
            dragonBond = nextBond,
            dragonLevel = state.dragonLevel + if (nextBond / 100 > previousBondLevel) 1 else 0,
            coins = (state.coins + coinDelta).coerceAtLeast(0),
        )
        saveState(context, next)
        stateLiveData.postValue(next)
        return next
    }

    @Synchronized
    fun updateLiveMetrics(context: Context, metrics: PostureMetrics): HeadUpUiState {
        val previous = loadState(context.applicationContext)
        return previous.copy(metrics = metrics).also { stateLiveData.postValue(it) }
    }

    fun refreshDashboard(context: Context) {
        val appContext = context.applicationContext
        val owner = HeadUpAuthStore.currentUserId(appContext)
        executeDatabaseTask {
            refreshDashboardInternal(appContext, PostureDatabase.getInstance(appContext).postureRecordDao(), owner)
        }
    }

    fun resetCurrentAccount(context: Context, callback: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        val owner = HeadUpAuthStore.currentUserId(appContext)
        val accountPrefs = getPrefs(appContext)
        MonitoringSessionRecorder.afterPendingWrites {
            executeDatabaseTask(onError = { callback(false) }) {
                PostureDatabase.getInstance(appContext).resetUser(owner)
                File(appContext.cacheDir, "exports").listFiles()?.filter { it.extension == "csv" }?.forEach { it.delete() }
                check(accountPrefs.edit().clear().commit())
                mainThread.post {
                    if (owner == HeadUpAuthStore.currentUserId(appContext)) {
                        onAccountChanged(appContext)
                        callback(true)
                    }
                }
            }
        }
    }

    fun setForegroundScanActive(context: Context, active: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_FOREGROUND_SCAN_ACTIVE, active) }
    }

    fun isForegroundScanActive(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_FOREGROUND_SCAN_ACTIVE, false)

    fun isAlarmEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_ALARM_ENABLED, false)

    fun setAlarmEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_ALARM_ENABLED, enabled) }
        currentState(context)
    }

    fun isBackgroundGuardEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_BACKGROUND_GUARD_ENABLED, true)

    fun setBackgroundGuardEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_BACKGROUND_GUARD_ENABLED, enabled) }
        if (getMonitoringMode(context).recordsPosture) {
            startMonitoring(context, if (enabled) MonitoringMode.GUARDING else MonitoringMode.OBSERVATION)
        }
        currentState(context)
    }

    fun getMonitoringMode(context: Context): MonitoringMode =
        getPrefs(context).getString(KEY_MONITORING_MODE, MonitoringMode.OFF.name)
            ?.let { runCatching { MonitoringMode.valueOf(it) }.getOrNull() }
            ?: MonitoringMode.OFF

    fun getRequestedMonitoringMode(context: Context): MonitoringMode =
        getPrefs(context).getString(KEY_REQUESTED_MONITORING_MODE, null)
            ?.let { runCatching { MonitoringMode.valueOf(it) }.getOrNull() }
            ?.takeIf { it.recordsPosture }
            ?: if (isBackgroundGuardEnabled(context)) MonitoringMode.GUARDING else MonitoringMode.OBSERVATION

    fun isMonitoringEnabled(context: Context): Boolean =
        getMonitoringMode(context) != MonitoringMode.OFF

    @Synchronized
    fun startMonitoring(context: Context, mode: MonitoringMode) {
        require(mode.recordsPosture)
        getPrefs(context).edit {
            putString(KEY_REQUESTED_MONITORING_MODE, mode.name)
            putString(KEY_MONITORING_MODE, mode.name)
            putBoolean(KEY_BACKGROUND_GUARD_ENABLED, mode == MonitoringMode.GUARDING)
        }
        currentState(context)
    }

    @Synchronized
    fun setMonitoringRuntimeMode(context: Context, mode: MonitoringMode) {
        getPrefs(context).edit { putString(KEY_MONITORING_MODE, mode.name) }
        currentState(context)
    }

    @Synchronized
    fun stopMonitoring(context: Context) {
        getPrefs(context).edit {
            putString(KEY_MONITORING_MODE, MonitoringMode.OFF.name)
            remove(KEY_REQUESTED_MONITORING_MODE)
        }
        setPostureAlertActive(context, false)
        currentState(context)
    }

    fun isReminderVibrationEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_REMINDER_VIBRATION_ENABLED, true)

    fun setReminderVibrationEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_REMINDER_VIBRATION_ENABLED, enabled) }
    }

    fun isReminderNotificationEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_REMINDER_NOTIFICATION_ENABLED, true)

    fun setReminderNotificationEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_REMINDER_NOTIFICATION_ENABLED, enabled) }
    }

    fun getTargetInferenceFps(context: Context): Int =
        getPrefs(context).getInt(KEY_TARGET_INFERENCE_FPS, 5).coerceIn(1, 15)

    fun setTargetInferenceFps(context: Context, fps: Int) {
        getPrefs(context).edit { putInt(KEY_TARGET_INFERENCE_FPS, fps.coerceIn(1, 15)) }
        currentState(context)
    }

    fun isLeaderboardOptedIn(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_LEADERBOARD_OPT_IN, false)

    fun setLeaderboardOptIn(context: Context, optedIn: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_LEADERBOARD_OPT_IN, optedIn) }
    }

    fun isWarningOverlayEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_WARNING_OVERLAY_ENABLED, !BuildConfig.PLAY_OFFLINE)

    fun setWarningOverlayEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_WARNING_OVERLAY_ENABLED, enabled) }
        currentState(context)
    }

    fun isPetOverlayEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_PET_OVERLAY_ENABLED, !BuildConfig.PLAY_OFFLINE)

    fun setPetOverlayEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_PET_OVERLAY_ENABLED, enabled) }
        currentState(context)
    }

    fun arePoseConnectionsEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_POSE_CONNECTIONS_ENABLED, true)

    fun setPoseConnectionsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit { putBoolean(KEY_POSE_CONNECTIONS_ENABLED, enabled) }
    }

    fun getSelectedModel(context: Context): Int =
        getPrefs(context).getInt(KEY_SELECTED_MODEL, PoseLandmarkerHelper.MODEL_POSE_LANDMARKER_FULL)

    fun setSelectedModel(context: Context, model: Int) {
        getPrefs(context).edit { putInt(KEY_SELECTED_MODEL, model) }
    }

    fun getSelectedDelegate(context: Context): Int =
        getPrefs(context).getInt(KEY_SELECTED_DELEGATE, PoseLandmarkerHelper.DELEGATE_CPU)

    fun setSelectedDelegate(context: Context, delegate: Int) {
        getPrefs(context).edit { putInt(KEY_SELECTED_DELEGATE, delegate) }
    }

    fun exportRecords(context: Context, onError: () -> Unit, callback: (File) -> Unit) {
        val appContext = context.applicationContext
        val owner = HeadUpAuthStore.currentUserId(appContext)
        executeDatabaseTask(onError) {
            val dao = PostureDatabase.getInstance(appContext).postureRecordDao()
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            val exportDir = File(appContext.cacheDir, "exports").apply { mkdirs() }
            exportDir.listFiles()?.filter { it.extension == "csv" }?.forEach { it.delete() }
            val file = File.createTempFile("Head-Up-", ".csv", exportDir)
            try {
                file.bufferedWriter().use { writer ->
                    writer.appendLine(if (BuildConfig.PLAY_OFFLINE)
                        "time,angle,raw_angle,neck_flexion,shoulder_balance,screen_distance_cm,zone,source,rapid_fall"
                    else "time,user_id,angle,raw_angle,neck_flexion,shoulder_balance,screen_distance_cm,zone,source,rapid_fall,synced")
                    var timestamp = Long.MIN_VALUE
                    var id = 0L
                    while (true) {
                        val rows = dao.exportPage(owner, timestamp, id)
                        if (rows.isEmpty()) break
                        rows.forEach { record ->
                            writer.append(dateFormat.format(Date(record.timestampMs)))
                            if (!BuildConfig.PLAY_OFFLINE) writer.append(",${record.userId}")
                            writer.append(",${record.angleDegrees},${record.rawAngleDegrees}")
                            writer.append(",${record.neckFlexionDegrees},${record.shoulderBalanceDegrees}")
                            writer.append(",${record.screenDistanceCm ?: ""},${record.zone},${record.source}")
                            writer.append(",${record.isRapidFall}")
                            if (!BuildConfig.PLAY_OFFLINE) writer.append(",${record.isSynced}")
                            writer.appendLine()
                        }
                        timestamp = rows.last().timestampMs
                        id = rows.last().id
                    }
                }
            } catch (error: Exception) {
                file.delete()
                throw error
            }
            mainThread.post {
                if (owner == HeadUpAuthStore.currentUserId(appContext)) callback(file) else file.delete()
            }
        }
    }

    fun getRecordStats(context: Context, onError: () -> Unit, callback: (count: Int, unsynced: Int) -> Unit) {
        val appContext = context.applicationContext
        val owner = HeadUpAuthStore.currentUserId(appContext)
        executeDatabaseTask(onError) {
            val dao = PostureDatabase.getInstance(appContext).postureRecordDao()
            val count = dao.count(owner)
            val unsynced = dao.unsyncedCount(owner)
            mainThread.post {
                if (owner == HeadUpAuthStore.currentUserId(appContext)) {
                    databaseError.value = false
                    callback(count, unsynced)
                }
            }
        }
    }

    private fun refreshDashboardInternal(context: Context, dao: PostureRecordDao, owner: String) {
        val todayStart = startOfDay(System.currentTimeMillis())
        val firstDay = addDays(todayStart, -6)
        val healthSummaries = (0..6).map { index ->
            val dayStart = addDays(firstDay, index)
            val dayEnd = addDays(dayStart, 1)
            summarizeHealthDay(dayStart, dao.recordsBetween(owner, dayStart, dayEnd))
        }
        val summaries = healthSummaries.map { it.toDailyPostureSummary() }

        val dashboard = PostureDashboard(
            today = summaries.lastOrNull() ?: DailyPostureSummary(todayStart, 0L, 0L, 0L, 0),
            week = summaries,
            todayHealth = healthSummaries.lastOrNull() ?: emptyHealthSummary(todayStart),
            weekHealth = healthSummaries,
            insights = generateInsights(context, healthSummaries),
        )
        if (!BuildConfig.PLAY_OFFLINE && !CloudSave.preserveHistory(context, owner)) {
            dao.deleteOlderThan(owner, addDays(todayStart, -HISTORY_RETENTION_DAYS))
        }

        var trackedDays = 0
        for (summary in summaries.asReversed()) {
            if (summary.safeSeconds + summary.warningSeconds + summary.dangerSeconds <= 0L) break
            trackedDays++
        }
        mainThread.post {
            if (!HeadUpAuthStore.hasSession(context) || owner != HeadUpAuthStore.currentUserId(context)) return@post
            databaseError.value = false
            dashboardLiveData.value = dashboard
            synchronized(this) {
                val state = loadState(context)
                if (state.consecutiveDays != trackedDays) {
                    val next = state.copy(consecutiveDays = trackedDays)
                    saveState(context, next)
                    stateLiveData.postValue(next)
                }
            }
        }
    }

    private fun generateInsights(context: Context, summaries: List<DailyHealthTrendSummary>): List<PostureInsight> {
        val today = summaries.lastOrNull() ?: return emptyList()
        val totalSeconds = today.totalSeconds
        if (totalSeconds < 300L) {
            return listOf(
                PostureInsight(
                    context.getString(R.string.insight_collecting_title),
                    context.getString(R.string.insight_collecting_desc),
                ),
            )
        }

        val safePercent = today.safePercent
        val insights = mutableListOf<PostureInsight>()
        when {
            safePercent >= 90 -> insights += PostureInsight(
                context.getString(R.string.insight_posture_excellent_title),
                context.getString(R.string.insight_posture_excellent_desc, safePercent),
                InsightLevel.SUCCESS,
            )
            safePercent >= 70 -> insights += PostureInsight(
                context.getString(R.string.insight_posture_stable_title),
                context.getString(R.string.insight_posture_stable_desc, safePercent),
            )
            else -> insights += PostureInsight(
                context.getString(R.string.insight_posture_attention_title),
                context.getString(R.string.insight_posture_attention_desc),
                InsightLevel.WARNING,
            )
        }
        if (today.dangerEvents > 10) {
            insights += PostureInsight(
                context.getString(R.string.insight_slouch_events_title),
                context.getString(R.string.insight_slouch_events_desc, today.dangerEvents),
                InsightLevel.WARNING,
            )
        }
        if (today.closeScreenSeconds >= 300L) {
            insights += PostureInsight(
                context.getString(R.string.insight_close_screen_title),
                context.getString(R.string.insight_close_screen_desc, formatDurationForInsight(context, today.closeScreenSeconds)),
                InsightLevel.WARNING,
            )
        }
        if (today.shoulderImbalanceEvents >= 6) {
            insights += PostureInsight(
                context.getString(R.string.insight_shoulder_title),
                context.getString(R.string.insight_shoulder_desc, today.shoulderImbalanceEvents),
                InsightLevel.WARNING,
            )
        }

        val previousTracked = summaries.dropLast(1).lastOrNull { it.totalSeconds >= 300L }
        if (previousTracked != null) {
            val delta = today.safePercent - previousTracked.safePercent
            when {
                delta >= 10 -> insights += PostureInsight(
                    context.getString(R.string.insight_trend_improving_title),
                    context.getString(R.string.insight_trend_improving_desc, delta),
                    InsightLevel.SUCCESS,
                )
                delta <= -10 -> insights += PostureInsight(
                    context.getString(R.string.insight_trend_declining_title),
                    context.getString(R.string.insight_trend_declining_desc, -delta),
                    InsightLevel.WARNING,
                )
            }
        }
        return insights
    }

    private fun summarizeHealthDay(dayStart: Long, records: List<PostureRecordEntity>): DailyHealthTrendSummary {
        var previousDanger = false
        var dangerEvents = 0
        var previousShoulderImbalance = false
        var shoulderImbalanceEvents = 0
        var previousRapidFall = false
        var rapidFallEvents = 0
        records.forEach { record ->
            val danger = record.zone == PostureZone.DANGER.name
            if (danger && !previousDanger) dangerEvents++
            previousDanger = danger

            val shoulderImbalance = record.shoulderBalanceDegrees >= 8
            if (shoulderImbalance && !previousShoulderImbalance) shoulderImbalanceEvents++
            previousShoulderImbalance = shoulderImbalance

            if (record.isRapidFall && !previousRapidFall) rapidFallEvents++
            previousRapidFall = record.isRapidFall
        }
        fun secondsFor(zone: PostureZone): Long = records
            .filter { it.zone == zone.name }
            .sumOf { it.durationMs } / 1_000L
        val totalDurationMs = records.sumOf { it.durationMs }.coerceAtLeast(1L)
        val averageAngle = if (records.isEmpty()) 0 else
            (records.sumOf { (it.angleDegrees * it.durationMs).toDouble() } / totalDurationMs).toInt()
        val screenDistanceRecords = records.filter { it.screenDistanceCm != null && it.durationMs > 0L }
        val screenDistanceDurationMs = screenDistanceRecords.sumOf { it.durationMs }.coerceAtLeast(1L)
        val averageScreenDistance = screenDistanceRecords
            .takeIf { it.isNotEmpty() }
            ?.let { items ->
                (items.sumOf { ((it.screenDistanceCm ?: 0) * it.durationMs).toDouble() } / screenDistanceDurationMs).toInt()
            }
        return DailyHealthTrendSummary(
            dayStartMs = dayStart,
            safeSeconds = secondsFor(PostureZone.SAFE),
            warningSeconds = secondsFor(PostureZone.WARNING),
            dangerSeconds = secondsFor(PostureZone.DANGER),
            dangerEvents = dangerEvents,
            averageAngleDegrees = averageAngle,
            peakAngleDegrees = records.maxOfOrNull { it.angleDegrees } ?: 0,
            closeScreenSeconds = records
                .filter { (it.screenDistanceCm ?: Int.MAX_VALUE) < 30 }
                .sumOf { it.durationMs } / 1_000L,
            veryCloseScreenSeconds = records
                .filter { (it.screenDistanceCm ?: Int.MAX_VALUE) < 20 }
                .sumOf { it.durationMs } / 1_000L,
            shoulderImbalanceEvents = shoulderImbalanceEvents,
            rapidFallEvents = rapidFallEvents,
            averageScreenDistanceCm = averageScreenDistance,
        )
    }

    private fun DailyHealthTrendSummary.toDailyPostureSummary(): DailyPostureSummary =
        DailyPostureSummary(
            dayStartMs = dayStartMs,
            safeSeconds = safeSeconds,
            warningSeconds = warningSeconds,
            dangerSeconds = dangerSeconds,
            dangerEvents = dangerEvents,
        )

    private fun emptyHealthSummary(dayStart: Long): DailyHealthTrendSummary =
        DailyHealthTrendSummary(dayStart, 0L, 0L, 0L, 0, 0, 0, 0L, 0L, 0, 0, null)

    private fun formatDurationForInsight(context: Context, seconds: Long): String {
        val hours = seconds / 3_600L
        val minutes = (seconds % 3_600L) / 60L
        return if (hours > 0L) context.getString(R.string.hours_minutes_format, hours, minutes)
        else context.getString(R.string.minutes_only_format, minutes)
    }

    private fun loadState(context: Context): HeadUpUiState {
        val prefs = getPrefs(context)
        val today = startOfDay(System.currentTimeMillis())
        val storedDay = prefs.getLong(KEY_STATE_DAY, today)
        val isToday = storedDay == today
        return HeadUpUiState(
            metrics = stateLiveData.value?.metrics ?: PostureAnalyzer.defaultMetrics(),
            goodPostureSecondsToday = if (isToday) prefs.getLong(KEY_GOOD_SECONDS, 0L) else 0L,
            warningSecondsToday = if (isToday) prefs.getLong(KEY_WARNING_SECONDS, 0L) else 0L,
            dangerSecondsToday = if (isToday) prefs.getLong(KEY_DANGER_SECONDS, 0L) else 0L,
            eyeRestCountToday = if (isToday) prefs.getInt(KEY_EYE_REST_COUNT, 0) else 0,
            consecutiveDays = prefs.getInt(KEY_CONSECUTIVE_DAYS, 0),
            dragonEnergy = prefs.getInt(KEY_DRAGON_ENERGY, 50),
            dragonLevel = prefs.getInt(KEY_DRAGON_LEVEL, 1),
            dragonBond = prefs.getInt(KEY_DRAGON_BOND, 0),
            selectedPetId = prefs.getString(KEY_SELECTED_PET, VirtualPetCatalog.DEFAULT_PET_ID)
                ?.takeIf { id -> VirtualPetCatalog.all.any { it.id == id } }
                ?: VirtualPetCatalog.DEFAULT_PET_ID,
            coins = prefs.getInt(KEY_COINS, 0),
            lastUpdatedMs = if (isToday) prefs.getLong(KEY_LAST_UPDATED, 0L) else 0L,
            calibrationProfile = getCalibration(context),
            ownedShopItems = prefs.getStringSet(KEY_OWNED_ITEMS, emptySet())?.toSet().orEmpty(),
            equippedShopItems = prefs.getStringSet(KEY_EQUIPPED_ITEMS, emptySet())?.toSet().orEmpty(),
            claimedTasks = if (isToday) prefs.getStringSet(KEY_CLAIMED_TASKS, emptySet())?.toSet().orEmpty() else emptySet(),
            isAlarmEnabled = prefs.getBoolean(KEY_ALARM_ENABLED, false),
            isPostureAlertActive = postureAlertActive,
            monitoringMode = getMonitoringMode(context),
            targetInferenceFps = getTargetInferenceFps(context),
        )
    }

    private fun saveState(context: Context, state: HeadUpUiState) {
        getPrefs(context).edit {
            putLong(KEY_STATE_DAY, startOfDay(System.currentTimeMillis()))
            putLong(KEY_GOOD_SECONDS, state.goodPostureSecondsToday)
            putLong(KEY_WARNING_SECONDS, state.warningSecondsToday)
            putLong(KEY_DANGER_SECONDS, state.dangerSecondsToday)
            putInt(KEY_EYE_REST_COUNT, state.eyeRestCountToday)
            putInt(KEY_CONSECUTIVE_DAYS, state.consecutiveDays)
            putInt(KEY_DRAGON_ENERGY, state.dragonEnergy)
            putInt(KEY_DRAGON_LEVEL, state.dragonLevel)
            putInt(KEY_DRAGON_BOND, state.dragonBond)
            putString(KEY_SELECTED_PET, state.selectedPetId)
            putInt(KEY_COINS, state.coins)
            putLong(KEY_LAST_UPDATED, state.lastUpdatedMs)
            putStringSet(KEY_OWNED_ITEMS, state.ownedShopItems)
            putStringSet(KEY_EQUIPPED_ITEMS, state.equippedShopItems)
            putStringSet(KEY_CLAIMED_TASKS, state.claimedTasks)
        }
    }

    internal fun getPrefs(context: Context): SharedPreferences =
        sharedPrefs ?: synchronized(this) {
            sharedPrefs ?: createEncryptedPrefs(context.applicationContext).also { sharedPrefs = it }
        }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val owner = HeadUpAuthStore.currentUserId(context)
        val legacy = HeadUpPrefs.encryptedOrPrivate(context, PREFS_NAME)
        // Bind pre-upgrade preferences only to a session that existed at upgrade time.
        val ownerKey = "legacy_owner"
        if (!legacy.contains(ownerKey)) {
            val previousOwner = if (HeadUpAuthStore.hasSession(context)) owner else ""
            legacy.edit { putString(ownerKey, previousOwner) }
        }
        return if (legacy.getString(ownerKey, null) == owner) legacy
        else HeadUpPrefs.encryptedOrPrivate(context, "${PREFS_NAME}_$owner")
    }

    private fun executeDatabaseTask(onError: () -> Unit = {}, task: () -> Unit) {
        databaseExecutor.execute {
            try {
                task()
            } catch (error: Exception) {
                databaseError.postValue(true)
                mainThread.post { onError() }
                Log.e(TAG, "Posture database task failed.", error)
            }
        }
    }

    private fun startOfDay(timeMs: Long): Long = Calendar.getInstance().run {
        timeInMillis = timeMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        timeInMillis
    }

    private fun addDays(timeMs: Long, days: Int): Long = Calendar.getInstance().run {
        timeInMillis = timeMs
        add(Calendar.DAY_OF_YEAR, days)
        timeInMillis
    }
}
