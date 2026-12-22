package com.example.feature.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.core.designsystem.MarkdownContent
import com.example.domain.models.AIConversation
import com.example.domain.models.AIMessage
import com.example.domain.models.AIToolRisk
import com.example.domain.models.ApprovalStatus
import com.example.domain.models.MessageRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIAssistantScreen(
  viewModel: AIAssistantViewModel,
  onOpenSettings: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors
  var providerMenuOpen by remember { mutableStateOf(false) }
  var repoMenuOpen by remember { mutableStateOf(false) }
  var modelPickerOpen by remember { mutableStateOf(false) }
  var historySheetOpen by remember { mutableStateOf(false) }
  var renamingConversation by remember { mutableStateOf<AIConversation?>(null) }
  var renameText by remember { mutableStateOf("") }
  val listState = rememberLazyListState()

  DisposableEffect(Unit) {
    onDispose { viewModel.dismissError() }
  }

  val activeConvId = state.activeConversation?.id
  val scopedMessages =
    remember(state.messages, activeConvId) {
      state.messages.filter { activeConvId != null && it.conversationId == activeConvId }
    }
  val activeDraft = state.streamingDraft?.takeIf { it.conversationId == activeConvId }
  val displayMessages =
    if (activeDraft != null) scopedMessages + activeDraft else scopedMessages
  val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

  LaunchedEffect(activeConvId, displayMessages.size, activeDraft?.content?.length, imeOpen) {
    if (displayMessages.isNotEmpty()) {
      listState.animateScrollToItem(displayMessages.lastIndex)
    }
  }

  LaunchedEffect(modelPickerOpen, state.activeProvider?.id) {
    if (modelPickerOpen && state.activeProvider != null && state.availableModels.isEmpty() && !state.isLoadingModels) {
      viewModel.fetchAvailableModels()
    }
  }

  val chatControlsReady =
    state.activeProvider != null && state.disclosureAccepted && state.activeRepository != null

  BoxWithConstraints(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("ai_screen")) {
    val compactHeight = maxHeight < 420.dp
    Column(modifier = Modifier.fillMaxSize()) {
    // Top AI Header with Repo Switcher, Provider Selector, New Chat, and History Actions
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .background(ext.surfaceSubtle)
          .padding(horizontal = 16.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text(
            "AI Git Assistant",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          state.activeProvider?.let { p ->
            Row(
              modifier =
                Modifier.background(ext.branchBg, MaterialTheme.shapes.small)
                  .padding(horizontal = 7.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                Icons.Filled.Security,
                contentDescription = "Permission tier",
                tint = ext.branch,
                modifier = Modifier.size(12.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(p.permissionLevel.label, style = MaterialTheme.typography.labelSmall, color = ext.branch)
            }
          }
        }

        if (chatControlsReady) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
              onClick = { viewModel.createNewChat() },
              modifier = Modifier.testTag("ai_new_chat_btn"),
            ) {
              Icon(
                Icons.Filled.AddComment,
                contentDescription = "Create new chat",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
            IconButton(
              onClick = { historySheetOpen = true },
              modifier = Modifier.testTag("ai_chat_history_btn"),
            ) {
              Icon(
                Icons.Filled.History,
                contentDescription = "Chat history",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      // Isolated Repository Picker, Active Provider Picker & Model Picker
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box {
          val activeRepo = state.activeRepository
          Row(
            modifier =
              Modifier.background(ext.surfaceElevated, MaterialTheme.shapes.small)
                .border(1.dp, ext.border, MaterialTheme.shapes.small)
                .clickable(enabled = state.repositories.isNotEmpty()) { repoMenuOpen = true }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("ai_repo_selector"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              Icons.Filled.Folder,
              contentDescription = "Active repository",
              tint = ext.branch,
              modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text =
                if (activeRepo != null) "${activeRepo.name} (${activeRepo.currentBranch})"
                else "No repository",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (state.repositories.isNotEmpty()) {
              Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = "Switch repository",
                tint = ext.textMuted,
                modifier = Modifier.size(16.dp),
              )
            }
          }
          DropdownMenu(
            expanded = repoMenuOpen,
            onDismissRequest = { repoMenuOpen = false },
          ) {
            state.repositories.forEach { repo ->
              val isSelected = repo.id == activeRepo?.id
              DropdownMenuItem(
                text = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text("${repo.name} (${repo.currentBranch})")
                    if (isSelected) {
                      Icon(
                        Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                      )
                    }
                  }
                },
                onClick = {
                  repoMenuOpen = false
                  viewModel.selectRepository(repo.id)
                },
              )
            }
          }
        }

        Box {
          Row(
            modifier =
              Modifier.background(ext.surfaceElevated, MaterialTheme.shapes.small)
                .border(1.dp, ext.border, MaterialTheme.shapes.small)
                .clickable { if (state.providers.isNotEmpty()) providerMenuOpen = true }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("ai_provider_selector"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = state.activeProvider?.name ?: "No provider",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (state.providers.isNotEmpty()) {
              Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = "Switch AI provider",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
              )
            }
          }
          DropdownMenu(
            expanded = providerMenuOpen,
            onDismissRequest = { providerMenuOpen = false },
          ) {
            state.providers.forEach { p ->
              DropdownMenuItem(
                text = { Text("${p.name} (${p.providerType.displayName})") },
                onClick = {
                  providerMenuOpen = false
                  viewModel.selectProvider(p.id)
                },
              )
            }
          }
        }

        state.activeProvider?.let { activeProvider ->
          Row(
            modifier =
              Modifier.background(ext.surfaceElevated, MaterialTheme.shapes.small)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.small)
                .clickable { modelPickerOpen = true }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("ai_model_selector"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              Icons.Filled.Tune,
              contentDescription = "Select model",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
              text = activeProvider.modelId,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Icon(
              Icons.Filled.ArrowDropDown,
              contentDescription = "Browse models",
              tint = ext.textMuted,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }

      if (chatControlsReady) {
        val conv = state.activeConversation
        val repoName = state.activeRepository?.name.orEmpty()
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(ext.canvas.copy(alpha = 0.7f), MaterialTheme.shapes.small)
              .border(1.dp, ext.border, MaterialTheme.shapes.small)
              .clickable { historySheetOpen = true }
              .padding(horizontal = 10.dp, vertical = 7.dp)
              .testTag("ai_active_chat_banner"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              Icons.Outlined.ChatBubbleOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = conv?.title ?: "New Chat",
              style = MaterialTheme.typography.labelMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(Modifier.width(8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              Icons.Filled.Lock,
              contentDescription = "Isolated to $repoName",
              tint = ext.textMuted,
              modifier = Modifier.size(11.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = "${state.conversations.size} chat${if (state.conversations.size == 1) "" else "s"} · $repoName",
              style = MaterialTheme.typography.labelSmall,
              color = ext.textMuted,
              maxLines = 1,
            )
          }
        }
      }
    }

    if (state.isSending) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    if (state.activeProvider == null) {
      Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Icon(
            Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
          )
          Spacer(Modifier.height(8.dp))
          Text("AI Assistant is Optional", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(4.dp))
          Text(
            "GitFlow works completely offline and without AI. If you want AI-assisted diff analysis, commit message drafting, or controlled Git operations, configure your own OpenAI, Anthropic, Gemini, DeepSeek, or custom endpoint in Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(12.dp))
          Button(onClick = onOpenSettings, modifier = Modifier.testTag("configure_ai_btn")) {
            Text("Configure AI Provider")
          }
        }
      }
      return@Column
    }

    if (!state.disclosureAccepted) {
      Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        GitFlowPanel(borderColor = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()) {
          Text("AI Data Sharing Notice", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(6.dp))
          Text(
            "When you ask the assistant about your repository, selected diffs, file snippets, and commit messages are sent directly from your device to '${state.activeProvider?.name}' (${state.activeProvider?.baseUrl}). Credentials, .env files, private keys, and .git internals are always blocked.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(12.dp))
          Button(
            onClick = { viewModel.acceptPrivacyDisclosure() },
            modifier = Modifier.testTag("accept_ai_disclosure"),
          ) {
            Text("I Understand — Enable Assistant")
          }
        }
      }
      return@Column
    }

    if (state.activeRepository == null) {
      Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Select a Repository", style = MaterialTheme.typography.titleMedium)
          Text(
            "Open or create a repository first so the assistant can inspect its status and diffs.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        }
      }
      return@Column
    }

    state.errorMessage?.let { err ->
      GitFlowPanel(
        borderColor = ext.removed,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(err, style = MaterialTheme.typography.bodyMedium, color = ext.removed, modifier = Modifier.weight(1f))
          TextButton(onClick = { viewModel.dismissError() }) { Text("OK") }
        }
      }
    }

    LazyColumn(
      state = listState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (displayMessages.isEmpty()) {
        item {
          GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
            Text(
              "Isolated chat for ${state.activeRepository?.name} (${state.activeRepository?.currentBranch})",
              style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
              "Every repository keeps its own private chat threads and history so the AI never confuses files, branches, or remotes across repos. Ask about diffs, draft commits, or run multi-step Git actions.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
          }
        }
      } else {
        itemsIndexed(displayMessages, key = { idx, msg -> "${idx}_${msg.id}" }) { _, msg ->
          AIMessageBubble(
            message = msg,
            isBusy = state.isSending,
            onApprove = { callId -> viewModel.resolveToolApproval(msg, callId, approved = true) },
            onReject = { callId -> viewModel.resolveToolApproval(msg, callId, approved = false) },
            onApproveAll = { viewModel.resolveAllToolApprovals(msg, approved = true) },
            onRejectAll = { viewModel.resolveAllToolApprovals(msg, approved = false) },
          )
        }
      }
    }

    // Quick Prompt Chips (hidden only when vertical space is tight with keyboard open)
    if (!compactHeight) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        listOf(
          "Analyze my current changes",
          "Stage, commit, and push my changes",
          "Push my latest commits to GitHub",
        ).forEach { prompt ->
          FilterChip(
            selected = false,
            onClick = { if (!state.isSending) viewModel.sendPrompt(prompt) },
            label = { Text(prompt, style = MaterialTheme.typography.labelSmall) },
          )
        }
      }
    }

    // Input Bar
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(ext.surfaceSubtle)
          .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      OutlinedTextField(
        value = state.promptInput,
        onValueChange = viewModel::updatePromptInput,
        placeholder = { Text("Ask GitFlow AI about ${state.activeRepository?.name ?: "repo"}...") },
        modifier = Modifier.weight(1f).testTag("ai_prompt_input"),
        maxLines = 4,
      )
      Spacer(Modifier.width(8.dp))
      IconButton(
        onClick = { viewModel.sendPrompt() },
        enabled = state.promptInput.isNotBlank() && !state.isSending,
        modifier = Modifier.testTag("ai_send_btn"),
      ) {
        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send prompt")
      }
    }
    }
  }

  // Per-Repository Chat History Sheet
  val currentRepo = state.activeRepository
  if (historySheetOpen && currentRepo != null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val repoConversations =
      remember(state.conversations, currentRepo.id) {
        state.conversations.filter { it.repositoryId == currentRepo.id }
      }

    ModalBottomSheet(
      onDismissRequest = { historySheetOpen = false },
      sheetState = sheetState,
      containerColor = ext.surfaceSubtle,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
            .testTag("ai_history_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Chat History", style = MaterialTheme.typography.titleMedium)
            Text(
              "Isolated to ${currentRepo.name} (${currentRepo.currentBranch})",
              style = MaterialTheme.typography.labelSmall,
              color = ext.branch,
            )
          }
          Button(
            onClick = {
              viewModel.createNewChat()
              historySheetOpen = false
            },
            modifier = Modifier.testTag("ai_history_new_chat_btn"),
          ) {
            Icon(Icons.Filled.AddComment, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("New Chat")
          }
        }

        HorizontalDivider(color = ext.border)

        if (repoConversations.isEmpty()) {
          GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
            Text(
              "No chats yet for ${currentRepo.name}.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(repoConversations, key = { it.id }) { conv ->
              val isActive = conv.id == state.activeConversation?.id
              GitFlowPanel(
                elevated = isActive,
                borderColor = if (isActive) MaterialTheme.colorScheme.primary else ext.border,
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable {
                      viewModel.selectConversation(conv.id)
                      historySheetOpen = false
                    }
                    .testTag("ai_history_item_${conv.id}"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      Text(
                        text = conv.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                      )
                      if (isActive) {
                        Text(
                          text = "Active",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.primary,
                        )
                      }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                      text = "Updated ${formatRelativeTimestamp(conv.updatedAt)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = ext.textMuted,
                    )
                  }
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                      onClick = {
                        renamingConversation = conv
                        renameText = conv.title
                      },
                      modifier = Modifier.testTag("ai_rename_chat_${conv.id}"),
                    ) {
                      Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Rename chat",
                        tint = ext.textMuted,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                    IconButton(
                      onClick = { viewModel.deleteConversation(conv.id) },
                      modifier = Modifier.testTag("ai_delete_chat_${conv.id}"),
                    ) {
                      Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Delete chat",
                        tint = ext.removed,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  renamingConversation?.let { target ->
    AlertDialog(
      onDismissRequest = { renamingConversation = null },
      title = { Text("Rename Chat") },
      text = {
        OutlinedTextField(
          value = renameText,
          onValueChange = { renameText = it },
          label = { Text("Chat title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("ai_rename_chat_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.renameConversation(target.id, renameText)
            renamingConversation = null
          },
          enabled = renameText.isNotBlank(),
          modifier = Modifier.testTag("ai_rename_chat_confirm"),
        ) {
          Text("Save")
        }
      },
      dismissButton = {
        TextButton(onClick = { renamingConversation = null }) {
          Text("Cancel")
        }
      },
    )
  }

  val activeProviderForPicker = state.activeProvider
  if (modelPickerOpen && activeProviderForPicker != null) {
    ModelPickerDialog(
      providerName = activeProviderForPicker.name,
      selectedModelId = activeProviderForPicker.modelId,
      models = state.availableModels,
      isLoading = state.isLoadingModels,
      errorMessage = state.modelsError,
      onRefresh = { viewModel.fetchAvailableModels() },
      onSelectModel = { picked -> viewModel.selectModel(picked) },
      onDismiss = { modelPickerOpen = false },
    )
  }
}

private fun formatRelativeTimestamp(timestampMillis: Long): String {
  val diff = (System.currentTimeMillis() - timestampMillis).coerceAtLeast(0L)
  val minutes = diff / 60_000L
  val hours = diff / 3_600_000L
  val days = diff / 86_400_000L
  return when {
    minutes < 1L -> "just now"
    minutes < 60L -> "${minutes}m ago"
    hours < 24L -> "${hours}h ago"
    days < 7L -> "${days}d ago"
    else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMillis))
  }
}

@Composable
private fun AIMessageBubble(
  message: AIMessage,
  isBusy: Boolean,
  onApprove: (String) -> Unit,
  onReject: (String) -> Unit,
  onApproveAll: () -> Unit,
  onRejectAll: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  val isUser = message.role == MessageRole.USER
  val pendingCount = message.toolCalls.count { it.status == ApprovalStatus.PENDING }

  GitFlowPanel(
    elevated = isUser,
    borderColor = if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else ext.border,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(
      text = if (isUser) "You" else if (message.isStreaming) "Assistant · streaming" else "Assistant",
      style = MaterialTheme.typography.labelSmall,
      color = if (isUser) MaterialTheme.colorScheme.primary else ext.branch,
    )
    Spacer(Modifier.height(6.dp))
    if (isUser) {
      Text(text = message.content, style = MaterialTheme.typography.bodyMedium)
    } else if (message.content.isNotBlank()) {
      MarkdownContent(markdown = message.content, modifier = Modifier.fillMaxWidth())
    }

    if (message.toolCalls.isNotEmpty()) {
      Spacer(Modifier.height(10.dp))
      if (pendingCount >= 2) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onApproveAll,
            enabled = !isBusy,
            modifier = Modifier.testTag("approve_all_tools_btn"),
          ) {
            Icon(Icons.Filled.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Approve All ($pendingCount)")
          }
          OutlinedButton(
            onClick = onRejectAll,
            enabled = !isBusy,
            modifier = Modifier.testTag("reject_all_tools_btn"),
          ) {
            Text("Reject All")
          }
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        message.toolCalls.forEach { call ->
          val riskColor =
            when (call.risk) {
              AIToolRisk.SENSITIVE -> ext.removed
              AIToolRisk.WRITE -> ext.modified
              AIToolRisk.READ_ONLY -> ext.added
            }
          GitFlowPanel(borderColor = riskColor.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${call.risk.name} · ${call.toolName}",
                style = MaterialTheme.typography.labelSmall,
                color = riskColor,
              )
              if (call.status == ApprovalStatus.EXECUTED) {
                Icon(
                  Icons.Filled.CheckCircle,
                  contentDescription = "Executed",
                  tint = ext.added,
                  modifier = Modifier.size(14.dp),
                )
              }
            }
            Spacer(Modifier.height(2.dp))
            Text(text = call.summary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            when (call.status) {
              ApprovalStatus.PENDING -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Button(
                    onClick = { onApprove(call.callId) },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("approve_tool_${call.toolName}"),
                  ) {
                    Text("Approve & Run")
                  }
                  OutlinedButton(
                    onClick = { onReject(call.callId) },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("reject_tool_${call.toolName}"),
                  ) {
                    Text("Reject")
                  }
                }
              }
              ApprovalStatus.APPROVED,
              ApprovalStatus.EXECUTED -> {
                val preview =
                  call.resultMessage
                    .orEmpty()
                    .lineSequence()
                    .take(4)
                    .joinToString("\n")
                    .take(260)
                Text(
                  text = if (preview.isBlank()) "Executed." else "Output: $preview",
                  style = MaterialTheme.typography.labelSmall,
                  color = ext.added,
                )
              }
              ApprovalStatus.REJECTED -> {
                Text("Rejected by user.", style = MaterialTheme.typography.labelSmall, color = ext.textMuted)
              }
              ApprovalStatus.FAILED -> {
                Text(
                  text = call.resultMessage ?: "Execution failed.",
                  style = MaterialTheme.typography.labelSmall,
                  color = ext.removed,
                )
              }
            }
          }
        }
      }
    }
  }
}
