package com.example.viewmodel

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AudioSettingsStore
import com.example.update.ApkDownloadResult
import com.example.update.AppReleaseInfo
import com.example.update.AppUpdateConfig
import com.example.update.AppUpdateRepository
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableRelease: AppReleaseInfo? = null,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyApkPath: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val hasAvailableUpdate: Boolean
        get() = availableRelease != null

    val downloadProgressFraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else null
}

/**
 * Manages foreground-only GitHub release checks (throttled to max once per 12h on launch),
 * in-app APK downloading with SHA-256 digest verification, and cleanup after install.
 * Zero WorkManager / AlarmManager / background workers.
 */
class AppUpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AppUpdateRepository(application)
    private val settingsStore = AudioSettingsStore(application)

    private val _uiState = MutableStateFlow(AppUpdateUiState())
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private val _installApkEvents = MutableSharedFlow<File>(extraBufferCapacity = 1)
    val installApkEvents: SharedFlow<File> = _installApkEvents.asSharedFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val autoCheckTriggered = AtomicBoolean(false)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    fun cleanupStaleApks() {
        if (!AppUpdateConfig.IN_APP_UPDATES_ENABLED) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.cleanupUpdatesDir()
        }
    }

    /**
     * Foreground-only auto-check invoked after the first frame draws.
     * Respects the user's "Auto-check on launch" toggle (default ON) and the 12-hour throttle.
     */
    fun maybeAutoCheckOnLaunch(isForeground: Boolean) {
        if (!AppUpdateConfig.IN_APP_UPDATES_ENABLED) return
        if (!isForeground) return
        if (!autoCheckTriggered.compareAndSet(false, true)) return

        viewModelScope.launch {
            val settings = withContext(Dispatchers.IO) {
                settingsStore.settingsFlow.first()
            }
            if (!settings.autoCheckUpdates) return@launch
            val now = System.currentTimeMillis()
            if (now - settings.lastUpdateCheckMs < AppUpdateConfig.AUTO_CHECK_INTERVAL_MS) {
                return@launch
            }
            runCheck(userInitiated = false)
        }
    }

    fun checkForUpdatesManual() {
        runCheck(userInitiated = true)
    }

    private fun runCheck(userInitiated: Boolean) {
        if (!AppUpdateConfig.IN_APP_UPDATES_ENABLED) return
        if (checkJob?.isActive == true) return
        checkJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isChecking = true,
                errorMessage = null,
                statusMessage = if (userInitiated) "Checking GitHub for updates…" else _uiState.value.statusMessage
            )

            val result = repository.checkLatestRelease(BuildConfig.VERSION_NAME)
            withContext(Dispatchers.IO) {
                settingsStore.setLastUpdateCheckMs(System.currentTimeMillis())
            }

            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.value = _uiState.value.copy(
                        isChecking = false,
                        availableRelease = result.release,
                        showDialog = true,
                        errorMessage = null,
                        statusMessage = "Update ${result.release.tagName} available"
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.value = _uiState.value.copy(
                        isChecking = false,
                        availableRelease = null,
                        errorMessage = null,
                        statusMessage = "You're up to date (v${BuildConfig.VERSION_NAME})"
                    )
                    if (userInitiated) {
                        _snackbarEvents.tryEmit("KS Music v${BuildConfig.VERSION_NAME} is up to date.")
                    }
                }
                is UpdateCheckResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isChecking = false,
                        errorMessage = if (userInitiated) result.friendlyMessage else null,
                        statusMessage = if (userInitiated) result.friendlyMessage else _uiState.value.statusMessage
                    )
                    if (userInitiated) {
                        _snackbarEvents.tryEmit(result.friendlyMessage)
                    }
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (_uiState.value.availableRelease != null) {
            _uiState.value = _uiState.value.copy(showDialog = true, errorMessage = null)
        } else {
            checkForUpdatesManual()
        }
    }

    fun dismissUpdateDialog() {
        if (_uiState.value.isDownloading) {
            cancelDownload()
        }
        _uiState.value = _uiState.value.copy(showDialog = false, errorMessage = null)
    }

    fun startDownloadAndInstall() {
        if (!AppUpdateConfig.IN_APP_UPDATES_ENABLED) return
        val release = _uiState.value.availableRelease ?: return
        if (downloadJob?.isActive == true) return

        downloadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isDownloading = true,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
                errorMessage = null,
                readyApkPath = null
            )
            try {
                when (val result = repository.downloadAndVerifyApk(release) { downloaded, total ->
                    _uiState.value = _uiState.value.copy(
                        downloadedBytes = downloaded,
                        totalBytes = total
                    )
                }) {
                    is ApkDownloadResult.Success -> {
                        _uiState.value = _uiState.value.copy(
                            isDownloading = false,
                            readyApkPath = result.apkFile.absolutePath,
                            errorMessage = null
                        )
                        _installApkEvents.tryEmit(result.apkFile)
                    }
                    is ApkDownloadResult.Error -> {
                        _uiState.value = _uiState.value.copy(
                            isDownloading = false,
                            errorMessage = result.friendlyMessage
                        )
                        _snackbarEvents.tryEmit(result.friendlyMessage)
                    }
                }
            } catch (_: CancellationException) {
                _uiState.value = _uiState.value.copy(
                    isDownloading = false,
                    downloadedBytes = 0L,
                    readyApkPath = null
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.value = _uiState.value.copy(
            isDownloading = false,
            downloadedBytes = 0L,
            readyApkPath = null
        )
        cleanupStaleApks()
    }

    fun onInstallFlowCompleted(errorMessage: String? = null) {
        _uiState.value = _uiState.value.copy(
            readyApkPath = null,
            errorMessage = errorMessage
        )
        if (!errorMessage.isNullOrBlank()) {
            _snackbarEvents.tryEmit(errorMessage)
        }
        cleanupStaleApks()
    }

    fun getPendingInstallFile(): File? {
        val path = _uiState.value.readyApkPath ?: return null
        val file = File(path)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    override fun onCleared() {
        checkJob?.cancel()
        downloadJob?.cancel()
        super.onCleared()
    }
}
