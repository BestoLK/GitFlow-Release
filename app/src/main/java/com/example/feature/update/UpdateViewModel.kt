package com.example.feature.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.BuildConfig
import com.example.core.common.AppResult
import com.example.data.update.UpdateInstaller
import com.example.domain.models.UpdateCheckFrequency
import com.example.domain.models.UpdateReleaseInfo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UpdateStatus {
  IDLE,
  CHECKING,
  UP_TO_DATE,
  UPDATE_AVAILABLE,
  DOWNLOADING,
  DOWNLOADED,
  CHECK_ERROR,
  DOWNLOAD_ERROR,
}

data class UpdateUiState(
  val appName: String = "GitFlow",
  val currentVersionName: String = BuildConfig.VERSION_NAME,
  val currentVersionCode: Int = BuildConfig.VERSION_CODE,
  val status: UpdateStatus = UpdateStatus.IDLE,
  val latestRelease: UpdateReleaseInfo? = null,
  val isUpdateAvailable: Boolean = false,
  val downloadProgress: Float = 0f,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = 0L,
  val downloadedFile: File? = null,
  val errorTitle: String? = null,
  val errorMessage: String? = null,
  val errorHint: String? = null,
  val installPermissionRequired: Boolean = false,
  val noticeMessage: String? = null,
  val lastCheckedAt: Long? = null,
  val autoCheckEnabled: Boolean = true,
  val checkFrequency: UpdateCheckFrequency = UpdateCheckFrequency.DAILY,
  val latestKnownVersionName: String? = null,
  val latestKnownVersionCode: Int? = null,
  val showUpdateDialog: Boolean = false,
  val receiveBetaUpdates: Boolean = true,
)

class UpdateViewModel(private val container: AppContainer) : ViewModel() {

  private val _uiState = MutableStateFlow(UpdateUiState())
  val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

  private var downloadJob: Job? = null

  /** Version code for which the automatic dialog was already shown this session. */
  private var sessionPromptedVersionCode: Int? = null

  init {
    viewModelScope.launch {
      container.settingsRepository.observeSettings().collect { settings ->
        _uiState.update {
          it.copy(
            lastCheckedAt = settings.lastUpdateCheckAt,
            autoCheckEnabled = settings.autoUpdateCheckEnabled,
            checkFrequency = UpdateCheckFrequency.fromHours(settings.updateCheckIntervalHours),
            latestKnownVersionName = settings.latestKnownVersionName,
            latestKnownVersionCode = settings.latestKnownVersionCode,
            receiveBetaUpdates = settings.receiveBetaUpdates,
          )
        }
      }
    }
  }

  fun onScreenOpened() {
    val state = _uiState.value
    val stale =
      state.lastCheckedAt == null || System.currentTimeMillis() - state.lastCheckedAt > STALE_CHECK_MS
    if (state.status == UpdateStatus.IDLE ||
      (state.status == UpdateStatus.UP_TO_DATE && stale)
    ) {
      checkForUpdates()
    }
  }

  /**
   * Automatic check run whenever the app comes to the foreground. Shows the update dialog
   * when a newer, not-yet-acknowledged version is available; stays silent when up to date,
   * the check fails, or the version was already dismissed/acknowledged. Skips entirely when
   * automatic checks are disabled in Settings (manual checks still work).
   */
  fun onAppOpened() {
    val state = _uiState.value
    if (state.status == UpdateStatus.CHECKING || state.status == UpdateStatus.DOWNLOADING) {
      return
    }
    val now = System.currentTimeMillis()
    val lastChecked = state.lastCheckedAt
    val checkedRecently = lastChecked != null && now - lastChecked < STALE_CHECK_MS
    // Skip a redundant network round-trip if we already checked within the debounce window.
    if (state.status != UpdateStatus.IDLE && checkedRecently) return
    viewModelScope.launch {
      val settings = container.settingsRepository.getSettings()
      if (!settings.autoUpdateCheckEnabled) return@launch
      checkForUpdates(showDialogWhenAvailable = true)
    }
  }

  fun checkForUpdates(showDialogWhenAvailable: Boolean = false) {
    val current = _uiState.value
    if (current.status == UpdateStatus.CHECKING || current.status == UpdateStatus.DOWNLOADING) {
      return
    }
    _uiState.update {
      it.copy(
        status = UpdateStatus.CHECKING,
        errorTitle = null,
        errorMessage = null,
        errorHint = null,
        noticeMessage = null,
      )
    }
    viewModelScope.launch {
      val receiveBeta = container.settingsRepository.getSettings().receiveBetaUpdates
      when (val result = container.updateRepository.checkForUpdate(receiveBeta)) {
        is AppResult.Failure -> {
          val now = System.currentTimeMillis()
          container.settingsRepository.updateSettings { it.copy(lastUpdateCheckAt = now) }
          _uiState.update {
            it.copy(
              status = UpdateStatus.CHECK_ERROR,
              errorTitle = result.error.title,
              errorMessage = result.error.message,
              errorHint = result.error.recoveryHint,
              lastCheckedAt = now,
            )
          }
        }
        is AppResult.Success -> {
          val data = result.data
          val release = data.latestRelease
          val now = System.currentTimeMillis()
          container.settingsRepository.updateSettings {
            it.copy(
              lastUpdateCheckAt = now,
              latestKnownVersionName = release?.versionName ?: data.currentVersionName,
              latestKnownVersionCode = release?.versionCode,
            )
          }
          val existing =
            if (data.isUpdateAvailable && release != null) {
              container.updateRepository.findVerifiedDownload(release)
            } else {
              null
            }
          if (data.isUpdateAvailable && release != null) {
            _uiState.update {
              it.copy(
                status =
                  if (existing != null) UpdateStatus.DOWNLOADED else UpdateStatus.UPDATE_AVAILABLE,
                latestRelease = release,
                isUpdateAvailable = true,
                downloadProgress = if (existing != null) 1f else 0f,
                downloadedBytes = existing?.length() ?: 0L,
                totalBytes = release.apkSizeBytes,
                downloadedFile = existing,
                errorTitle = null,
                errorMessage = null,
                errorHint = null,
                noticeMessage = null,
                lastCheckedAt = now,
              )
            }
          } else {
            _uiState.update {
              it.copy(
                status = UpdateStatus.UP_TO_DATE,
                latestRelease = release,
                isUpdateAvailable = false,
                downloadProgress = 0f,
                downloadedBytes = 0L,
                totalBytes = release?.apkSizeBytes ?: 0L,
                downloadedFile = null,
                errorTitle = null,
                errorMessage = null,
                errorHint = null,
                noticeMessage = null,
                lastCheckedAt = now,
              )
            }
          }
          if (showDialogWhenAvailable) {
            maybeShowUpdateDialog()
          }
        }
      }
    }
  }

  /**
   * Decides whether the automatic update dialog should be shown for the current state.
   * Never nags: dismissed/acknowledged versions, already-downloaded updates, and
   * already-prompted sessions are all skipped.
   */
  private suspend fun maybeShowUpdateDialog() {
    val state = _uiState.value
    if (!state.isUpdateAvailable) return
    val release = state.latestRelease ?: return
    if (state.status == UpdateStatus.DOWNLOADED && state.downloadedFile != null) {
      // Already downloaded and verified - treat as acknowledged, do not prompt again.
      acknowledgeVersion(release)
      return
    }
    val settings = container.settingsRepository.getSettings()
    if (release.versionCode != null &&
      settings.updatePromptDismissedVersionCode == release.versionCode
    ) {
      return
    }
    if (sessionPromptedVersionCode != null && sessionPromptedVersionCode == release.versionCode) {
      return
    }
    sessionPromptedVersionCode = release.versionCode
    _uiState.update { it.copy(showUpdateDialog = true) }
  }

  private fun acknowledgeVersion(release: UpdateReleaseInfo) {
    val versionCode = release.versionCode ?: return
    sessionPromptedVersionCode = versionCode
    viewModelScope.launch {
      container.settingsRepository.updateSettings {
        it.copy(updatePromptDismissedVersionCode = versionCode)
      }
    }
  }

  /** User dismissed or deferred the update prompt. Remember it so it is not shown again. */
  fun dismissUpdateDialog() {
    val release = _uiState.value.latestRelease
    val versionCode = release?.versionCode
    _uiState.update { it.copy(showUpdateDialog = false) }
    cancelDownload()
    if (versionCode != null) {
      sessionPromptedVersionCode = versionCode
      viewModelScope.launch {
        container.settingsRepository.updateSettings {
          it.copy(updatePromptDismissedVersionCode = versionCode)
        }
      }
    }
  }

  fun downloadUpdate() {
    val state = _uiState.value
    val release = state.latestRelease ?: return
    if (state.status == UpdateStatus.DOWNLOADING) return

    downloadJob =
      viewModelScope.launch {
        _uiState.update {
          it.copy(
            status = UpdateStatus.DOWNLOADING,
            downloadProgress = 0f,
            downloadedBytes = 0L,
            totalBytes = release.apkSizeBytes,
            downloadedFile = null,
            errorTitle = null,
            errorMessage = null,
            errorHint = null,
            noticeMessage = null,
          )
        }
        try {
          val result =
            container.updateRepository.downloadApk(release) { downloaded, total ->
              val fraction =
                if (total > 0L) {
                  (downloaded.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
                } else {
                  0f
                }
              _uiState.update {
                it.copy(
                  downloadProgress = fraction,
                  downloadedBytes = downloaded,
                  totalBytes = if (total > 0L) total else it.totalBytes,
                )
              }
            }
          when (result) {
            is AppResult.Success -> {
              acknowledgeVersion(release)
              _uiState.update {
                it.copy(
                  status = UpdateStatus.DOWNLOADED,
                  downloadedFile = result.data,
                  downloadProgress = 1f,
                  downloadedBytes = result.data.length(),
                  totalBytes = result.data.length(),
                  errorTitle = null,
                  errorMessage = null,
                  errorHint = null,
                  noticeMessage = "Download complete and verified. Ready to install.",
                )
              }
            }
            is AppResult.Failure ->
              _uiState.update {
                it.copy(
                  status = UpdateStatus.DOWNLOAD_ERROR,
                  downloadProgress = 0f,
                  downloadedBytes = 0L,
                  downloadedFile = null,
                  errorTitle = result.error.title,
                  errorMessage = result.error.message,
                  errorHint = result.error.recoveryHint,
                  noticeMessage = null,
                )
              }
          }
        } catch (ce: CancellationException) {
          _uiState.update {
            it.copy(
              status = UpdateStatus.UPDATE_AVAILABLE,
              downloadProgress = 0f,
              downloadedBytes = 0L,
              downloadedFile = null,
              noticeMessage = "Download cancelled.",
            )
          }
          throw ce
        } finally {
          downloadJob = null
        }
      }
  }

  fun cancelDownload() {
    downloadJob?.cancel()
  }

  fun installUpdate() {
    val state = _uiState.value
    val file = state.downloadedFile ?: return
    val release = state.latestRelease ?: return
    if (state.status != UpdateStatus.DOWNLOADED) return

    if (!UpdateInstaller.canRequestPackageInstalls(container.appContext)) {
      _uiState.update {
        it.copy(
          installPermissionRequired = true,
          errorTitle = null,
          errorMessage = null,
          errorHint = null,
          noticeMessage = null,
        )
      }
      return
    }

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          noticeMessage = "Verifying update before installation...",
          errorTitle = null,
          errorMessage = null,
          errorHint = null,
        )
      }
      when (val verified = container.updateRepository.verifyDownloadedApk(file, release)) {
        is AppResult.Failure ->
          _uiState.update {
            it.copy(
              status = UpdateStatus.DOWNLOAD_ERROR,
              downloadedFile = null,
              errorTitle = verified.error.title,
              errorMessage = verified.error.message,
              errorHint = verified.error.recoveryHint,
              noticeMessage = null,
            )
          }
        is AppResult.Success -> {
          when (val started = UpdateInstaller.startInstaller(container.appContext, verified.data)) {
            is AppResult.Success -> {
              acknowledgeVersion(release)
              _uiState.update {
                it.copy(
                  installPermissionRequired = false,
                  noticeMessage =
                    "Package installer opened. Confirm the installation to finish updating GitFlow.",
                )
              }
            }
            is AppResult.Failure ->
              _uiState.update {
                it.copy(
                  errorTitle = started.error.title,
                  errorMessage = started.error.message,
                  errorHint = started.error.recoveryHint,
                  noticeMessage = null,
                )
              }
          }
        }
      }
    }
  }

  fun onInstallPermissionResult() {
    if (UpdateInstaller.canRequestPackageInstalls(container.appContext)) {
      _uiState.update { it.copy(installPermissionRequired = false) }
      installUpdate()
    } else {
      _uiState.update {
        it.copy(
          installPermissionRequired = false,
          errorTitle = "Install Permission Required",
          errorMessage = "Allow GitFlow to install unknown apps, then tap Install Update again.",
          errorHint = "Settings > Apps > Special access > Install unknown apps > GitFlow",
          noticeMessage = null,
        )
      }
    }
  }

  fun setReceiveBetaUpdates(enabled: Boolean) {
    if (_uiState.value.receiveBetaUpdates == enabled) return
    viewModelScope.launch {
      container.settingsRepository.updateSettings { it.copy(receiveBetaUpdates = enabled) }
      _uiState.update { it.copy(receiveBetaUpdates = enabled) }
      // Re-evaluate the feed right away so turning beta on/off takes effect immediately.
      val state = _uiState.value
      if (state.status != UpdateStatus.CHECKING && state.status != UpdateStatus.DOWNLOADING) {
        checkForUpdates(showDialogWhenAvailable = state.showUpdateDialog)
      }
    }
  }

  fun dismissError() {
    _uiState.update { it.copy(errorTitle = null, errorMessage = null, errorHint = null) }
  }

  companion object {
    private const val STALE_CHECK_MS = 15 * 60 * 1000L
  }
}
