package com.example.feature.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.MarkdownContent
import kotlin.math.roundToInt

/**
 * Automatic update dialog shown on app launch (and when the app returns to the foreground)
 * when a newer, not-yet-acknowledged version is available. Shows the version, publish date,
 * changelog and a download/install button, and never appears when the app is up to date.
 */
@Composable
fun UpdatePromptDialog(
  state: UpdateUiState,
  onDownload: () -> Unit,
  onCancelDownload: () -> Unit,
  onInstall: () -> Unit,
  onLater: () -> Unit,
  onBetaChange: (Boolean) -> Unit = {},
) {
  val release = state.latestRelease ?: return
  val ext = GitFlowPalette.colors
  val context = LocalContext.current

  AlertDialog(
    onDismissRequest = onLater,
    modifier = Modifier.testTag("update_prompt_dialog"),
    icon = {
      Icon(
        imageVector = Icons.Filled.SystemUpdate,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Column {
        Text(
          if (release.isPrerelease) "GitFlow beta update available" else "GitFlow update available",
          style = MaterialTheme.typography.titleLarge,
        )
        Text(
          "Version v${release.versionName}",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        InfoRow("Installed", "v${state.currentVersionName}")
        InfoRow("New version", "v${release.versionName}")
        if (release.isPrerelease) InfoRow("Channel", "Beta pre-release")
        InfoRow("Published", formatReleaseDate(release.publishedAt))
        InfoRow("APK size", formatBytes(context, release.apkSizeBytes))

        if (state.status == UpdateStatus.DOWNLOADING) {
          Spacer(Modifier.height(8.dp))
          LinearProgressIndicator(
            progress = { state.downloadProgress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text =
              "${(state.downloadProgress.coerceIn(0f, 1f) * 100f).roundToInt()}% · " +
                "${formatBytes(context, state.downloadedBytes)} / ${formatBytes(context, state.totalBytes)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        if (state.status == UpdateStatus.DOWNLOADED) {
          Spacer(Modifier.height(8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.InstallMobile,
              contentDescription = null,
              tint = ext.added,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              "Downloaded and verified - ready to install.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.added,
            )
          }
        }

        if (state.status == UpdateStatus.DOWNLOAD_ERROR || state.status == UpdateStatus.CHECK_ERROR) {
          Spacer(Modifier.height(8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.ErrorOutline,
              contentDescription = null,
              tint = ext.removed,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = state.errorMessage ?: state.errorTitle ?: "Something went wrong.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.removed,
            )
          }
        }

        Spacer(Modifier.height(10.dp))
        Text(
          text = "What's new",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(4.dp))
        if (release.changelog.isBlank()) {
          Text(
            "No release notes were provided for this version.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        } else {
          MarkdownContent(
            markdown = release.changelog,
            modifier = Modifier.fillMaxWidth().testTag("update_prompt_changelog"),
          )
        }

        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            "Receive beta releases",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f),
          )
          Switch(
            checked = state.receiveBetaUpdates,
            onCheckedChange = onBetaChange,
            modifier = Modifier.testTag("update_prompt_beta_switch"),
          )
        }
      }
    },
    confirmButton = {
      when (state.status) {
        UpdateStatus.UPDATE_AVAILABLE ->
          Button(
            onClick = onDownload,
            modifier = Modifier.testTag("update_prompt_download_btn"),
          ) {
            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Download & Install")
          }
        UpdateStatus.DOWNLOADING ->
          OutlinedButton(
            onClick = onCancelDownload,
            modifier = Modifier.testTag("update_prompt_cancel_btn"),
          ) {
            Text("Cancel Download")
          }
        UpdateStatus.DOWNLOADED ->
          Button(
            onClick = onInstall,
            modifier = Modifier.testTag("update_prompt_install_btn"),
          ) {
            Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Install Update")
          }
        UpdateStatus.DOWNLOAD_ERROR ->
          Button(
            onClick = onDownload,
            modifier = Modifier.testTag("update_prompt_retry_btn"),
          ) {
            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Retry Download")
          }
        else -> Unit
      }
    },
    dismissButton = {
      TextButton(onClick = onLater, modifier = Modifier.testTag("update_prompt_later_btn")) {
        Text("Later")
      }
    },
  )
}
