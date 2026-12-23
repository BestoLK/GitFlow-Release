package com.example.feature.update

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.core.designsystem.MarkdownContent
import com.example.data.update.UpdateInstaller
import com.example.domain.models.UpdateCheckFrequency
import com.example.domain.models.UpdateReleaseInfo
import java.text.DateFormat
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun UpdateScreen(
  viewModel: UpdateViewModel,
  onBack: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors
  val context = LocalContext.current

  LaunchedEffect(Unit) { viewModel.onScreenOpened() }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      viewModel.onInstallPermissionResult()
    }
  LaunchedEffect(state.installPermissionRequired) {
    if (state.installPermissionRequired) {
      runCatching { permissionLauncher.launch(UpdateInstaller.unknownSourcesSettingsIntent(context)) }
        .onFailure { viewModel.onInstallPermissionResult() }
    }
  }

  Column(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("update_screen")) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("update_back_btn")) {
        Icon(
          imageVector = Icons.AutoMirrored.Filled.ArrowBack,
          contentDescription = "Back",
          tint = MaterialTheme.colorScheme.onSurface,
        )
      }
      Text(
        text = "App Updates",
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.weight(1f),
      )
      IconButton(
        onClick = { viewModel.checkForUpdates() },
        enabled = state.status != UpdateStatus.CHECKING && state.status != UpdateStatus.DOWNLOADING,
        modifier = Modifier.testTag("update_refresh_btn"),
      ) {
        Icon(
          imageVector = Icons.Filled.Refresh,
          contentDescription = "Check for updates",
          tint = MaterialTheme.colorScheme.primary,
        )
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        UpdateInstalledVersionCard(
          state = state,
          onCheckNow = { viewModel.checkForUpdates() },
        )
      }

      when (state.status) {
        UpdateStatus.IDLE,
        UpdateStatus.CHECKING -> {
          item { UpdateCheckingCard() }
        }
        UpdateStatus.UP_TO_DATE -> {
          item {
            UpdateUpToDateCard(
              state = state,
              onCheckAgain = { viewModel.checkForUpdates() },
            )
          }
        }
        UpdateStatus.UPDATE_AVAILABLE,
        UpdateStatus.DOWNLOADING,
        UpdateStatus.DOWNLOADED -> {
          state.latestRelease?.let { release ->
            if (state.errorTitle != null) {
              item {
                UpdateErrorCard(
                  title = state.errorTitle.orEmpty(),
                  message = state.errorMessage.orEmpty(),
                  hint = state.errorHint,
                  onDismiss = { viewModel.dismissError() },
                )
              }
            }
            item {
              UpdateDetailsCard(
                state = state,
                release = release,
                onDownload = { viewModel.downloadUpdate() },
                onCancelDownload = { viewModel.cancelDownload() },
                onInstall = { viewModel.installUpdate() },
              )
            }
          }
        }
        UpdateStatus.CHECK_ERROR -> {
          item {
            UpdateErrorCard(
              title = state.errorTitle ?: "Update Check Failed",
              message = state.errorMessage ?: "Could not check for updates.",
              hint = state.errorHint,
              onDismiss = { viewModel.dismissError() },
            )
          }
          item {
            Button(
              onClick = { viewModel.checkForUpdates() },
              modifier = Modifier.fillMaxWidth().testTag("update_retry_check_btn"),
            ) {
              Text("Check Again")
            }
          }
        }
        UpdateStatus.DOWNLOAD_ERROR -> {
          item {
            UpdateErrorCard(
              title = state.errorTitle ?: "Download Failed",
              message = state.errorMessage ?: "The update could not be downloaded.",
              hint = state.errorHint,
              onDismiss = { viewModel.dismissError() },
            )
          }
          if (state.latestRelease != null) {
            item {
              Button(
                onClick = { viewModel.downloadUpdate() },
                modifier = Modifier.fillMaxWidth().testTag("update_retry_download_btn"),
              ) {
                Text("Retry Download")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun UpdateInstalledVersionCard(
  state: UpdateUiState,
  onCheckNow: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(state.appName, style = MaterialTheme.typography.titleMedium)
        Text(
          "Installed version: v${state.currentVersionName} (code ${state.currentVersionCode})",
          style = MaterialTheme.typography.bodyMedium,
          color = ext.textMuted,
        )
      }
      StatusBadge(status = state.status)
    }
    Spacer(Modifier.height(10.dp))
    InfoRow("Last checked", formatTimestamp(state.lastCheckedAt))
    InfoRow(
      "Automatic checks",
      if (state.autoCheckEnabled) state.checkFrequency.label else "Off",
    )
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
      onClick = onCheckNow,
      enabled = state.status != UpdateStatus.CHECKING && state.status != UpdateStatus.DOWNLOADING,
      modifier = Modifier.fillMaxWidth().testTag("update_check_now_btn"),
    ) {
      Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(Modifier.width(6.dp))
      Text(if (state.status == UpdateStatus.CHECKING) "Checking..." else "Check for Updates")
    }
  }
}

@Composable
private fun UpdateCheckingCard() {
  val ext = GitFlowPalette.colors
  GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "Checking for updates...",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.weight(1f),
      )
    }
    Spacer(Modifier.height(6.dp))
    Text(
      "Contacting GitHub Releases for the latest version...",
      style = MaterialTheme.typography.bodyMedium,
      color = ext.textMuted,
    )
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
  }
}

@Composable
private fun UpdateUpToDateCard(
  state: UpdateUiState,
  onCheckAgain: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(
    modifier = Modifier.fillMaxWidth(),
    borderColor = ext.added.copy(alpha = 0.55f),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.CheckCircle,
        contentDescription = null,
        tint = ext.added,
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.width(8.dp))
      Text("GitFlow is up to date", style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(6.dp))
    Text(
      "You are running the latest available version (v${state.currentVersionName}).",
      style = MaterialTheme.typography.bodyMedium,
      color = ext.textMuted,
    )
    state.latestRelease?.let { release ->
      Spacer(Modifier.height(8.dp))
      InfoRow("Latest release", "v${release.versionName}")
      InfoRow("Published", formatReleaseDate(release.publishedAt))
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onCheckAgain, modifier = Modifier.fillMaxWidth()) {
      Text("Check Again")
    }
  }
}

@Composable
private fun UpdateDetailsCard(
  state: UpdateUiState,
  release: UpdateReleaseInfo,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onInstall: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  val context = LocalContext.current
  val accent =
    when (state.status) {
      UpdateStatus.DOWNLOADED -> ext.added
      UpdateStatus.DOWNLOADING -> MaterialTheme.colorScheme.primary
      else -> ext.modified
    }

  GitFlowPanel(modifier = Modifier.fillMaxWidth(), borderColor = accent.copy(alpha = 0.55f)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = if (state.status == UpdateStatus.DOWNLOADED) Icons.Filled.CheckCircle else Icons.Filled.Download,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.width(8.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text =
            when (state.status) {
              UpdateStatus.DOWNLOADED -> "Update downloaded"
              UpdateStatus.DOWNLOADING -> "Downloading update..."
              else -> "Update available"
            },
          style = MaterialTheme.typography.titleMedium,
          color = accent,
        )
        Text(
          text = release.title,
          style = MaterialTheme.typography.bodyMedium,
          color = ext.textMuted,
        )
      }
    }

    Spacer(Modifier.height(10.dp))
    InfoRow("Application", state.appName)
    InfoRow("Installed version", "v${state.currentVersionName} (code ${state.currentVersionCode})")
    InfoRow("New version", "v${release.versionName}" + (release.versionCode?.let { " (code $it)" } ?: ""))
    if (release.isPrerelease) InfoRow("Channel", "Beta pre-release")
    InfoRow("Published", formatReleaseDate(release.publishedAt))
    InfoRow("APK size", formatBytes(context, release.apkSizeBytes))
    InfoRow("APK asset", release.apkAssetName)
    release.sha256?.let { sha ->
      Spacer(Modifier.height(4.dp))
      Text("SHA-256", style = MaterialTheme.typography.labelSmall, color = ext.textMuted)
      Text(
        text = sha,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }

    if (state.status == UpdateStatus.DOWNLOADING) {
      Spacer(Modifier.height(12.dp))
      LinearProgressIndicator(
        progress = { state.downloadProgress.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text =
          "${(state.downloadProgress.coerceIn(0f, 1f) * 100f).roundToInt()}% · " +
            "${formatBytes(context, state.downloadedBytes)} / ${formatBytes(context, state.totalBytes)}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    if (state.noticeMessage != null) {
      Spacer(Modifier.height(10.dp))
      Text(
        text = state.noticeMessage.orEmpty(),
        style = MaterialTheme.typography.bodyMedium,
        color = ext.added,
        modifier = Modifier.testTag("update_notice"),
      )
    }

    if (state.status == UpdateStatus.DOWNLOADED && state.downloadedFile != null) {
      Spacer(Modifier.height(4.dp))
      Text(
        text =
          "Downloaded: ${formatBytes(context, state.downloadedFile.length())} · SHA-256 verified · Signature verified",
        style = MaterialTheme.typography.labelSmall,
        color = ext.textMuted,
      )
    }

    Spacer(Modifier.height(12.dp))
    when (state.status) {
      UpdateStatus.UPDATE_AVAILABLE -> {
        Button(
          onClick = onDownload,
          modifier = Modifier.fillMaxWidth().testTag("update_download_btn"),
        ) {
          Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Download Update")
        }
      }
      UpdateStatus.DOWNLOADING -> {
        OutlinedButton(
          onClick = onCancelDownload,
          modifier = Modifier.fillMaxWidth().testTag("update_cancel_download_btn"),
        ) {
          Text("Cancel Download")
        }
      }
      UpdateStatus.DOWNLOADED -> {
        Button(
          onClick = onInstall,
          modifier = Modifier.fillMaxWidth().testTag("update_install_btn"),
        ) {
          Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Install Update")
        }
      }
      else -> Unit
    }

    Spacer(Modifier.height(14.dp))
    Text("What's new", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
    if (release.changelog.isBlank()) {
      Text(
        "No release notes were provided for this version.",
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
      )
    } else {
      MarkdownContent(
        markdown = release.changelog,
        modifier = Modifier.fillMaxWidth().testTag("update_changelog"),
      )
    }
  }
}

@Composable
private fun UpdateErrorCard(
  title: String,
  message: String,
  hint: String?,
  onDismiss: (() -> Unit)? = null,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(
    modifier = Modifier.fillMaxWidth(),
    borderColor = ext.removed.copy(alpha = 0.65f),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.ErrorOutline,
        contentDescription = null,
        tint = ext.removed,
        modifier = Modifier.size(20.dp),
      )
      Spacer(Modifier.width(8.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = ext.removed,
        modifier = Modifier.weight(1f),
      )
      if (onDismiss != null) {
        TextButton(onClick = onDismiss) { Text("Dismiss") }
      }
    }
    if (message.isNotBlank()) {
      Spacer(Modifier.height(4.dp))
      Text(message, style = MaterialTheme.typography.bodyMedium)
    }
    if (!hint.isNullOrBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(hint, style = MaterialTheme.typography.bodyMedium, color = ext.textMuted)
    }
  }
}

@Composable
private fun StatusBadge(status: UpdateStatus) {
  val ext = GitFlowPalette.colors
  val (label, color) =
    when (status) {
      UpdateStatus.IDLE -> "Idle" to ext.textMuted
      UpdateStatus.CHECKING -> "Checking" to MaterialTheme.colorScheme.primary
      UpdateStatus.UP_TO_DATE -> "Up to date" to ext.added
      UpdateStatus.UPDATE_AVAILABLE -> "Update available" to ext.modified
      UpdateStatus.DOWNLOADING -> "Downloading" to MaterialTheme.colorScheme.primary
      UpdateStatus.DOWNLOADED -> "Ready to install" to ext.added
      UpdateStatus.CHECK_ERROR -> "Check failed" to ext.removed
      UpdateStatus.DOWNLOAD_ERROR -> "Download failed" to ext.removed
    }
  Box(
    modifier =
      Modifier.background(color.copy(alpha = 0.14f), MaterialTheme.shapes.small)
        .padding(horizontal = 8.dp, vertical = 4.dp)
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
      color = color,
    )
  }
}

@Composable
internal fun InfoRow(label: String, value: String) {
  val ext = GitFlowPalette.colors
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = ext.textMuted,
      modifier = Modifier.weight(0.4f),
    )
    Spacer(Modifier.width(8.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(0.6f),
    )
  }
}

@Composable
fun UpdateSettingsPanel(
  updateState: UpdateUiState,
  autoCheckEnabled: Boolean,
  checkFrequency: UpdateCheckFrequency,
  receiveBetaUpdates: Boolean,
  onAutoCheckChange: (Boolean) -> Unit,
  onFrequencyChange: (UpdateCheckFrequency) -> Unit,
  onReceiveBetaChange: (Boolean) -> Unit,
  onCheckNow: () -> Unit,
  onOpenUpdateCenter: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  var frequencyMenuOpen by remember { mutableStateOf(false) }
  val busy =
    updateState.status == UpdateStatus.CHECKING || updateState.status == UpdateStatus.DOWNLOADING

  GitFlowPanel(modifier = Modifier.fillMaxWidth().testTag("settings_update_panel")) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("App Updates", style = MaterialTheme.typography.titleMedium)
        Text(
          "Checks the official GitHub Releases feed for a newer GitFlow APK.",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
      StatusBadge(status = updateState.status)
    }

    Spacer(Modifier.height(8.dp))
    InfoRow(
      "Installed version",
      "v${updateState.currentVersionName} (code ${updateState.currentVersionCode})",
    )
    InfoRow(
      "Latest available",
      updateState.latestKnownVersionName?.let { "v$it" }
        ?: updateState.latestRelease?.versionName?.let { "v$it" }
        ?: "Not checked yet",
    )
    InfoRow("Last checked", formatTimestamp(updateState.lastCheckedAt))

    updateStatusSummary(updateState)?.let { (text, color) ->
      Spacer(Modifier.height(4.dp))
      Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.testTag("settings_update_status"),
      )
    }

    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Automatic update checks", style = MaterialTheme.typography.labelLarge)
        Text(
          "Runs in the background via WorkManager when a network is available.",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
      Switch(
        checked = autoCheckEnabled,
        onCheckedChange = onAutoCheckChange,
        modifier = Modifier.testTag("settings_auto_update_switch"),
      )
    }

    Spacer(Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Receive beta releases", style = MaterialTheme.typography.labelLarge)
        Text(
          "Include pre-release versions when checking for updates.",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
      Switch(
        checked = receiveBetaUpdates,
        onCheckedChange = onReceiveBetaChange,
        modifier = Modifier.testTag("settings_beta_updates_switch"),
      )
    }

    Spacer(Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text("Check frequency", style = MaterialTheme.typography.labelLarge)
      Box {
        OutlinedButton(
          onClick = { frequencyMenuOpen = true },
          enabled = autoCheckEnabled,
          modifier = Modifier.testTag("settings_update_frequency_btn"),
        ) {
          Text(checkFrequency.label)
        }
        DropdownMenu(
          expanded = frequencyMenuOpen,
          onDismissRequest = { frequencyMenuOpen = false },
        ) {
          UpdateCheckFrequency.entries.forEach { freq ->
            DropdownMenuItem(
              text = { Text(freq.label) },
              onClick = {
                frequencyMenuOpen = false
                onFrequencyChange(freq)
              },
            )
          }
        }
      }
    }

    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = onCheckNow,
        enabled = !busy,
        modifier = Modifier.weight(1f).testTag("settings_check_updates_btn"),
      ) {
        Text(if (updateState.status == UpdateStatus.CHECKING) "Checking..." else "Check Now")
      }
      OutlinedButton(
        onClick = onOpenUpdateCenter,
        modifier = Modifier.weight(1f).testTag("settings_open_update_center_btn"),
      ) {
        Text(if (updateState.isUpdateAvailable) "Update Now" else "Update Center")
      }
    }
  }
}

@Composable
private fun updateStatusSummary(state: UpdateUiState): Pair<String, Color>? {
  val ext = GitFlowPalette.colors
  val release = state.latestRelease
  return when (state.status) {
    UpdateStatus.IDLE -> null
    UpdateStatus.CHECKING -> "Checking for updates..." to MaterialTheme.colorScheme.primary
    UpdateStatus.UP_TO_DATE -> "GitFlow is up to date." to ext.added
    UpdateStatus.UPDATE_AVAILABLE ->
      (if (release?.isPrerelease == true) "Beta update available: v" else "Update available: v") +
        "${release?.versionName ?: state.latestKnownVersionName.orEmpty()}" to ext.modified
    UpdateStatus.DOWNLOADING ->
      "Downloading update... ${(state.downloadProgress.coerceIn(0f, 1f) * 100f).roundToInt()}%" to
        MaterialTheme.colorScheme.primary
    UpdateStatus.DOWNLOADED ->
      "Update v${release?.versionName ?: ""} downloaded and ready to install." to ext.added
    UpdateStatus.CHECK_ERROR ->
      "Check failed: ${state.errorMessage ?: state.errorTitle ?: "Unknown error"}" to ext.removed
    UpdateStatus.DOWNLOAD_ERROR ->
      "Download failed: ${state.errorMessage ?: state.errorTitle ?: "Unknown error"}" to ext.removed
  }
}

private fun formatTimestamp(timestampMillis: Long?): String =
  if (timestampMillis == null) {
    "Never"
  } else {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
      .format(Date(timestampMillis))
  }

internal fun formatReleaseDate(isoTimestamp: String): String {
  if (isoTimestamp.isBlank()) return "Unknown"
  return try {
    val parsed = OffsetDateTime.parse(isoTimestamp)
    DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm", Locale.getDefault()).format(parsed)
  } catch (_: Exception) {
    isoTimestamp
  }
}

internal fun formatBytes(context: android.content.Context, bytes: Long): String =
  when {
    bytes <= 0L -> "Unknown"
    else -> Formatter.formatShortFileSize(context, bytes)
  }
