package com.example.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.providers.AIModel
import com.example.core.common.AppCredits
import com.example.core.designsystem.GitFlowErrorCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.domain.models.AIPermissionLevel
import com.example.domain.models.AIProviderConfig
import com.example.domain.models.AIProviderType
import com.example.domain.models.ThemeMode
import com.example.domain.models.UpdateCheckFrequency
import com.example.feature.ai.ModelPickerDialog
import com.example.feature.update.UpdateSettingsPanel
import com.example.feature.update.UpdateViewModel

@Composable
fun SettingsScreen(
  viewModel: SettingsViewModel,
  updateViewModel: UpdateViewModel,
  onOpenUpdates: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val updateState by updateViewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors

  DisposableEffect(Unit) {
    onDispose { viewModel.dismissMessages() }
  }

  var showPatDialog by remember { mutableStateOf(false) }
  var showDeviceDialog by remember { mutableStateOf(false) }
  var showAiProviderDialog by remember { mutableStateOf<AIProviderConfig?>(null) }
  var showNewAiProvider by remember { mutableStateOf(false) }
  var showSecurityDialog by remember { mutableStateOf(false) }
  var showLicenseDialog by remember { mutableStateOf(false) }

  var authorName by remember(state.settings.defaultAuthorName) {
    mutableStateOf(state.settings.defaultAuthorName)
  }
  var authorEmail by remember(state.settings.defaultAuthorEmail) {
    mutableStateOf(state.settings.defaultAuthorEmail)
  }

  Column(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("settings_screen")) {
    if (state.isBusy) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }

      state.error?.let { err ->
        item { GitFlowErrorCard(error = err, onDismiss = { viewModel.dismissMessages() }) }
      }
      state.feedback?.let { msg ->
        item {
          GitFlowPanel(borderColor = ext.added.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(msg, style = MaterialTheme.typography.bodyMedium, color = ext.added, modifier = Modifier.weight(1f))
              TextButton(onClick = { viewModel.dismissMessages() }) { Text("OK") }
            }
          }
        }
      }

      // Experience Mode: Easy vs Advanced
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Advanced Git Mode", style = MaterialTheme.typography.titleMedium)
              Text(
                if (state.settings.advancedModeEnabled) {
                  "Enabled: Hunk staging, amend, interactive rebase, cherry-pick, revert, reset, merge, and Git config."
                } else {
                  "Easy Mode active: Streamlined workflows with plain-English guidance."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = ext.textMuted,
              )
            }
            Switch(
              checked = state.settings.advancedModeEnabled,
              onCheckedChange = viewModel::setAdvancedMode,
              modifier = Modifier.testTag("advanced_mode_switch"),
            )
          }
        }
      }

      // GitHub Accounts
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("GitHub Accounts", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(4.dp))
          Text(
            "Tokens are encrypted via Android Keystore AES-256-GCM and never logged.",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(8.dp))
          state.accounts.forEach { acct ->
            GitFlowPanel(
              elevated = true,
              borderColor = if (acct.isActive) MaterialTheme.colorScheme.primary else ext.border,
              modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("@${acct.username} (${acct.authType.name})", style = MaterialTheme.typography.labelLarge)
                  Text(acct.email, style = MaterialTheme.typography.labelSmall, color = ext.textMuted)
                }
                Row {
                  if (!acct.isActive) {
                    TextButton(onClick = { viewModel.switchAccount(acct.id) }) { Text("Use") }
                  }
                  TextButton(onClick = { viewModel.disconnectAccount(acct.id) }) {
                    Text("Disconnect", color = ext.removed)
                  }
                }
              }
            }
          }
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { showPatDialog = true },
              modifier = Modifier.weight(1f).testTag("add_github_pat_btn"),
            ) {
              Text("Connect PAT")
            }
            OutlinedButton(
              onClick = { showDeviceDialog = true },
              modifier = Modifier.weight(1f).testTag("add_github_device_btn"),
            ) {
              Text("OAuth Device Flow")
            }
          }
          if (state.accounts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { viewModel.loadNotifications() }) { Text("Check GitHub Notifications") }
            state.notifications.take(5).forEach { n ->
              Text(
                text = "• [${n.repoFullName}] ${n.title} (${n.reason})",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
              )
            }
          }
        }
      }

      // AI Providers (Optional)
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("AI Providers (Optional)", style = MaterialTheme.typography.titleMedium)
              Text(
                "Configure OpenAI, Anthropic, Gemini, DeepSeek, or Custom endpoints.",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
              )
            }
            Button(
              onClick = {
                viewModel.clearFetchedModels()
                showNewAiProvider = true
              },
              modifier = Modifier.testTag("add_ai_provider_btn"),
            ) {
              Text("Add")
            }
          }
          Spacer(Modifier.height(8.dp))
          state.providers.forEach { p ->
            GitFlowPanel(
              elevated = true,
              borderColor = if (p.isActive) MaterialTheme.colorScheme.primary else ext.border,
              modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("${p.name} · ${p.modelId}", style = MaterialTheme.typography.labelLarge)
                  Text(
                    "${p.providerType.displayName} · ${p.permissionLevel.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                  )
                }
                Row {
                  if (!p.isActive) {
                    TextButton(onClick = { viewModel.activateProvider(p.id) }) { Text("Activate") }
                  }
                  TextButton(
                    onClick = {
                      viewModel.clearFetchedModels()
                      showAiProviderDialog = p
                    }
                  ) { Text("Edit") }
                  TextButton(onClick = { viewModel.deleteProvider(p.id) }) {
                    Text("Delete", color = ext.removed)
                  }
                }
              }
            }
          }
        }
      }

      // Git Author Identity
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Default Git Author", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(8.dp))
          OutlinedTextField(
            value = authorName,
            onValueChange = { authorName = it },
            label = { Text("Author name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(6.dp))
          OutlinedTextField(
            value = authorEmail,
            onValueChange = { authorEmail = it },
            label = { Text("Author email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(8.dp))
          Button(onClick = { viewModel.saveGitAuthor(authorName, authorEmail) }) {
            Text("Save Identity")
          }
        }
      }

      // Background Sync & Theme
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Background Fetch (WorkManager)", style = MaterialTheme.typography.titleMedium)
              Text(
                "Periodically fetches remote refs without modifying local working files.",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
              )
            }
            Switch(
              checked = state.settings.backgroundSyncEnabled,
              onCheckedChange = viewModel::setBackgroundSync,
            )
          }
          Spacer(Modifier.height(12.dp))
          Text("Appearance Theme", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(6.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
              val selected = state.settings.themeMode == mode
              if (selected) {
                Button(onClick = { viewModel.setThemeMode(mode) }) { Text(mode.name) }
              } else {
                OutlinedButton(onClick = { viewModel.setThemeMode(mode) }) { Text(mode.name) }
              }
            }
          }
        }
      }

      // App Updates (GitHub Releases self-updater)
      item {
        UpdateSettingsPanel(
          updateState = updateState,
          autoCheckEnabled = state.settings.autoUpdateCheckEnabled,
          checkFrequency = UpdateCheckFrequency.fromHours(state.settings.updateCheckIntervalHours),
          receiveBetaUpdates = state.settings.receiveBetaUpdates,
          onAutoCheckChange = viewModel::setAutoUpdateChecks,
          onFrequencyChange = { viewModel.setUpdateCheckFrequency(it.hours) },
          onReceiveBetaChange = updateViewModel::setReceiveBetaUpdates,
          onCheckNow = { updateViewModel.checkForUpdates() },
          onOpenUpdateCenter = onOpenUpdates,
        )
      }

      // Security & License
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Security, Privacy & License", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showSecurityDialog = true }, modifier = Modifier.weight(1f)) {
              Text("Security & Privacy")
            }
            OutlinedButton(onClick = { showLicenseDialog = true }, modifier = Modifier.weight(1f)) {
              Text("Apache 2.0 License")
            }
          }
        }
      }

      // Credits
      item {
        val uriHandler = LocalUriHandler.current
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Credits", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(6.dp))
          Text(
            "Made by ${AppCredits.DEVELOPER}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            AppCredits.COMPANY,
            style = MaterialTheme.typography.labelMedium,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(10.dp))
          Text(
            "Telegram channel",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(2.dp))
          Text(
            text = AppCredits.TELEGRAM_URL,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier =
              Modifier.clickable { uriHandler.openUri(AppCredits.TELEGRAM_URL) }
                .testTag("settings_credits_telegram"),
          )
        }
      }
    }
  }

  if (showPatDialog) {
    var pat by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showPatDialog = false },
      title = { Text("Connect GitHub via PAT") },
      text = {
        OutlinedTextField(
          value = pat,
          onValueChange = { pat = it },
          label = { Text("Personal Access Token (ghp_... / github_pat_...)") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("pat_token_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showPatDialog = false
            viewModel.connectWithPat(pat)
          },
          enabled = pat.isNotBlank(),
          modifier = Modifier.testTag("confirm_pat_btn"),
        ) {
          Text("Verify & Save")
        }
      },
      dismissButton = { TextButton(onClick = { showPatDialog = false }) { Text("Cancel") } },
    )
  }

  if (showDeviceDialog || state.devicePrompt != null) {
    var clientId by remember(state.settings.githubOAuthClientId) {
      mutableStateOf(state.settings.githubOAuthClientId)
    }
    AlertDialog(
      onDismissRequest = {
        showDeviceDialog = false
        viewModel.cancelDeviceFlow()
      },
      title = { Text("GitHub OAuth Device Flow") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          val prompt = state.devicePrompt
          if (prompt == null) {
            Text(
              "Enter your public GitHub OAuth App Client ID (no client secret is stored in the APK).",
              style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
              value = clientId,
              onValueChange = { clientId = it },
              label = { Text("OAuth Client ID") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          } else {
            Text("1. Open: ${prompt.verificationUri}", style = MaterialTheme.typography.bodyMedium)
            Text("2. Enter code:", style = MaterialTheme.typography.bodyMedium)
            Text(
              text = prompt.userCode,
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            Text("Waiting for GitHub authorization...", style = MaterialTheme.typography.labelSmall)
          }
        }
      },
      confirmButton = {
        if (state.devicePrompt == null) {
          Button(
            onClick = { viewModel.startOAuthDeviceFlow(clientId) },
            enabled = clientId.isNotBlank(),
          ) { Text("Generate Code") }
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            showDeviceDialog = false
            viewModel.cancelDeviceFlow()
          }
        ) { Text("Cancel") }
      },
    )
  }

  if (showNewAiProvider || showAiProviderDialog != null) {
    AIProviderEditorDialog(
      existing = showAiProviderDialog,
      fetchedModels = state.fetchedModels,
      isFetchingModels = state.isFetchingModels,
      fetchModelsError = state.fetchModelsError,
      onFetchModels = { type, url, key ->
        viewModel.fetchModelsForConfig(type, url, key, showAiProviderDialog?.id)
      },
      onSave = { name, type, baseUrl, modelId, apiKey, temp, stream, tools, perm ->
        viewModel.saveAIProvider(
          existingId = showAiProviderDialog?.id,
          name = name,
          type = type,
          baseUrl = baseUrl,
          modelId = modelId,
          apiKey = apiKey,
          temperature = temp,
          streaming = stream,
          toolCalling = tools,
          permissionLevel = perm,
        )
        viewModel.clearFetchedModels()
        showNewAiProvider = false
        showAiProviderDialog = null
      },
      onDismiss = {
        viewModel.clearFetchedModels()
        showNewAiProvider = false
        showAiProviderDialog = null
      },
    )
  }

  if (showSecurityDialog) {
    AlertDialog(
      onDismissRequest = { showSecurityDialog = false },
      title = { Text("Security & Privacy Guarantees") },
      text = {
        Text(
          "• Local-first: Repositories stay on your device.\n" +
            "• Zero proprietary backend or telemetry.\n" +
            "• Credentials encrypted with Android Keystore AES-256-GCM.\n" +
            "• Path traversal & symlink escapes blocked on file ops and SAF imports.\n" +
            "• AI providers are optional, block credential files, and require explicit approval for write/sensitive Git actions.",
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = { TextButton(onClick = { showSecurityDialog = false }) { Text("Close") } },
    )
  }

  if (showLicenseDialog) {
    AlertDialog(
      onDismissRequest = { showLicenseDialog = false },
      title = { Text("Apache License 2.0") },
      text = {
        Text(
          "GitFlow is licensed under the Apache License, Version 2.0.\n\n" +
            "Licensed under the Apache License, Version 2.0 (the \"License\"); you may not use this software except in compliance with the License. See LICENSE in the project root for full terms.",
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = { TextButton(onClick = { showLicenseDialog = false }) { Text("Close") } },
    )
  }
}

@Composable
private fun AIProviderEditorDialog(
  existing: AIProviderConfig?,
  fetchedModels: List<AIModel>,
  isFetchingModels: Boolean,
  fetchModelsError: String?,
  onFetchModels: (AIProviderType, String, String) -> Unit,
  onSave: (String, AIProviderType, String, String, String, Float, Boolean, Boolean, AIPermissionLevel) -> Unit,
  onDismiss: () -> Unit,
) {
  var type by remember { mutableStateOf(existing?.providerType ?: AIProviderType.OPENAI_COMPATIBLE) }
  var name by remember { mutableStateOf(existing?.name ?: type.displayName) }
  var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: type.defaultBaseUrl) }
  var modelId by remember { mutableStateOf(existing?.modelId ?: "gpt-4o-mini") }
  var apiKey by remember { mutableStateOf("") }
  var temp by remember { mutableFloatStateOf(existing?.temperature ?: 0.2f) }
  var streaming by remember { mutableStateOf(existing?.streamingEnabled ?: true) }
  var tools by remember { mutableStateOf(existing?.toolCallingEnabled ?: true) }
  var perm by remember { mutableStateOf(existing?.permissionLevel ?: AIPermissionLevel.ASSISTED) }
  var typeMenuOpen by remember { mutableStateOf(false) }
  var permMenuOpen by remember { mutableStateOf(false) }
  var showModelPicker by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "Add AI Provider" else "Edit AI Provider") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          OutlinedButton(onClick = { typeMenuOpen = true }) { Text(type.displayName) }
          DropdownMenu(expanded = typeMenuOpen, onDismissRequest = { typeMenuOpen = false }) {
            AIProviderType.entries.forEach { t ->
              DropdownMenuItem(
                text = { Text(t.displayName) },
                onClick = {
                  typeMenuOpen = false
                  type = t
                  name = t.displayName
                  baseUrl = t.defaultBaseUrl
                  modelId =
                    when (t) {
                      AIProviderType.ANTHROPIC -> "claude-sonnet-4-20250514"
                      AIProviderType.GEMINI -> "gemini-2.5-flash"
                      AIProviderType.DEEPSEEK -> "deepseek-chat"
                      else -> "gpt-4o-mini"
                    }
                },
              )
            }
          }
          Spacer(Modifier.width(8.dp))
          OutlinedButton(onClick = { permMenuOpen = true }) { Text(perm.label) }
          DropdownMenu(expanded = permMenuOpen, onDismissRequest = { permMenuOpen = false }) {
            AIPermissionLevel.entries.forEach { level ->
              DropdownMenuItem(
                text = { Text(level.label) },
                onClick = {
                  permMenuOpen = false
                  perm = level
                },
              )
            }
          }
        }
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display name") }, singleLine = true)
        OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API Base URL") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = modelId,
            onValueChange = { modelId = it },
            label = { Text("Model ID") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("provider_model_id_input"),
          )
          Spacer(Modifier.width(6.dp))
          OutlinedButton(
            onClick = {
              showModelPicker = true
              onFetchModels(type, baseUrl, apiKey)
            },
            modifier = Modifier.testTag("fetch_models_btn"),
          ) {
            Text("Models")
          }
        }
        OutlinedTextField(
          value = apiKey,
          onValueChange = { apiKey = it },
          label = { Text(if (existing == null) "API Key" else "API Key (leave blank to keep)") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
        )
        Text("Temperature: ${"%.2f".format(temp)}", style = MaterialTheme.typography.labelSmall)
        Slider(value = temp, onValueChange = { temp = it }, valueRange = 0f..1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = streaming, onCheckedChange = { streaming = it })
          Text("Streaming")
          Spacer(Modifier.width(12.dp))
          Checkbox(checked = tools, onCheckedChange = { tools = it })
          Text("Tool calling")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(name, type, baseUrl, modelId, apiKey, temp, streaming, tools, perm) },
        enabled = modelId.isNotBlank() && (existing != null || apiKey.isNotBlank()),
      ) {
        Text("Save")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )

  if (showModelPicker) {
    ModelPickerDialog(
      providerName = name.ifBlank { type.displayName },
      selectedModelId = modelId,
      models = fetchedModels,
      isLoading = isFetchingModels,
      errorMessage = fetchModelsError,
      onRefresh = { onFetchModels(type, baseUrl, apiKey) },
      onSelectModel = { picked -> modelId = picked },
      onDismiss = { showModelPicker = false },
    )
  }
}
