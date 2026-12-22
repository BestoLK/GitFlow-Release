package com.example.feature.changes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.GitFlowError
import com.example.core.designsystem.BranchBadge
import com.example.core.designsystem.ChangeStatusBadge
import com.example.core.designsystem.DestructiveConfirmDialog
import com.example.core.designsystem.DiffFileCard
import com.example.core.designsystem.GitFlowErrorCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.core.designsystem.ImportRootFolderOption
import com.example.domain.models.ChangedFile

@Composable
fun ChangesScreen(
  viewModel: ChangesViewModel,
  onOpenSettings: () -> Unit,
  onOpenConflicts: (String) -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors
  val focusManager = LocalFocusManager.current
  val listState = rememberLazyListState()
  val snackbarHostState = remember { SnackbarHostState() }

  var repoPickerExpanded by remember { mutableStateOf(false) }
  var pendingUndoFile by remember { mutableStateOf<ChangedFile?>(null) }
  var showStagedDiff by remember { mutableStateOf(false) }

  DisposableEffect(Unit) {
    onDispose { viewModel.dismissMessages() }
  }

  // Clear text field focus before LazyColumn scrolls and disposes focused input nodes
  LaunchedEffect(listState.isScrollInProgress) {
    if (listState.isScrollInProgress) {
      focusManager.clearFocus()
    }
  }

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearFeedback()
    }
  }

  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) viewModel.previewImportFiles(uris)
    }

  val folderPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) viewModel.previewImportFolder(uri)
    }

  Box(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("changes_screen")) {
    Column(modifier = Modifier.fillMaxSize()) {
      if (state.isBusy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Changes & Commit", style = MaterialTheme.typography.headlineMedium)
            if (state.activeRepository != null) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { repoPickerExpanded = true }.padding(top = 2.dp),
              ) {
                Text(
                  text = state.activeRepository!!.name,
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                BranchBadge(
                  branchName = state.status?.currentBranch ?: state.activeRepository!!.currentBranch,
                  ahead = state.status?.aheadCount ?: 0,
                  behind = state.status?.behindCount ?: 0,
                )
                DropdownMenu(
                  expanded = repoPickerExpanded,
                  onDismissRequest = { repoPickerExpanded = false },
                ) {
                  state.repositories.forEach { repo ->
                    DropdownMenuItem(
                      text = { Text(repo.name) },
                      onClick = {
                        repoPickerExpanded = false
                        viewModel.selectRepository(repo.id)
                      },
                    )
                  }
                }
              }
            }
          }
        }
      }

      if (state.activeRepository == null) {
        item {
          GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
            Text("No repository selected", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
              "Create or clone a repository from the Repositories tab to stage and commit changes.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
          }
        }
        return@LazyColumn
      }

      state.error?.let { err ->
        item {
          GitFlowErrorCard(
            error = err,
            onDismiss = { viewModel.dismissMessages() },
            onRecoveryAction = { action ->
              when (action) {
                GitFlowError.RecoveryAction.PULL_AND_RETRY -> viewModel.pullAndRetry()
                GitFlowError.RecoveryAction.REAUTHENTICATE_GITHUB,
                GitFlowError.RecoveryAction.CONFIGURE_AUTHOR -> onOpenSettings()
                GitFlowError.RecoveryAction.RESOLVE_CONFLICTS ->
                  onOpenConflicts(state.activeRepository!!.id)
                GitFlowError.RecoveryAction.RETRY -> viewModel.refreshActiveStatus()
              }
            },
          )
        }
      }

      state.feedbackMessage?.let { msg ->
        item {
          GitFlowPanel(borderColor = ext.added.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Check, contentDescription = null, tint = ext.added, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(msg, style = MaterialTheme.typography.bodyMedium, color = ext.added, modifier = Modifier.weight(1f))
              TextButton(onClick = { viewModel.dismissMessages() }) { Text("OK") }
            }
          }
        }
      }

      // Import files / folders directly into repository for upload workflow
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Upload Files or Folders", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(4.dp))
          Text(
            "Import into local repository, preview diffs, stage, commit, and push via Git.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { filePicker.launch(arrayOf("*/*")) },
              modifier = Modifier.weight(1f).testTag("changes_import_files"),
            ) {
              Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Files")
            }
            OutlinedButton(
              onClick = { folderPicker.launch(null) },
              modifier = Modifier.weight(1f).testTag("changes_import_folder"),
            ) {
              Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Folder (SAF)")
            }
          }
        }
      }

      val status = state.status
      if (status != null && status.conflicting.isNotEmpty()) {
        item {
          GitFlowPanel(borderColor = ext.removed, modifier = Modifier.fillMaxWidth()) {
            Text(
              "${status.conflicting.size} Conflicting File(s)",
              style = MaterialTheme.typography.titleMedium,
              color = ext.removed,
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { onOpenConflicts(state.activeRepository!!.id) }) {
              Text("Resolve Merge Conflicts")
            }
          }
        }
      }

      // Commit Composer
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = state.commitMessage,
            onValueChange = viewModel::updateCommitMessage,
            label = { Text("Commit message") },
            placeholder = { Text("Describe what changed...") },
            modifier = Modifier.fillMaxWidth().testTag("commit_message_input"),
            minLines = 2,
            maxLines = 4,
          )
          if (state.advancedMode) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(checked = state.amendLastCommit, onCheckedChange = viewModel::toggleAmend)
              Text("Amend previous commit", style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                value = state.customAuthorName,
                onValueChange = { viewModel.updateCustomAuthor(it, state.customAuthorEmail) },
                label = { Text("Author name") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedTextField(
                value = state.customAuthorEmail,
                onValueChange = { viewModel.updateCustomAuthor(state.customAuthorName, it) },
                label = { Text("Author email") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
            }
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (!state.advancedMode) {
              Button(
                onClick = {
                  focusManager.clearFocus()
                  viewModel.saveAndSyncEasy()
                },
                enabled = !state.isBusy && (status?.totalPendingCount ?: 0) > 0,
                modifier = Modifier.weight(1f).testTag("easy_save_sync_button"),
              ) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.activeRepository?.remoteUrl.isNullOrBlank()) "Save Commit" else "Save & Push")
              }
              OutlinedButton(
                onClick = {
                  focusManager.clearFocus()
                  viewModel.pushCurrentBranch()
                },
                enabled = !state.isBusy,
                modifier = Modifier.testTag("push_button"),
              ) {
                val ahead = status?.aheadCount ?: 0
                Text(if (ahead > 0) "Push ($ahead)" else "Push")
              }
            } else {
              Button(
                onClick = {
                  focusManager.clearFocus()
                  viewModel.commitStaged()
                },
                enabled = !state.isBusy && (status?.staged?.isNotEmpty() == true || state.amendLastCommit),
                modifier = Modifier.weight(1f).testTag("commit_staged_button"),
              ) {
                Text(if (state.amendLastCommit) "Amend Commit" else "Commit Staged")
              }
              OutlinedButton(
                onClick = {
                  focusManager.clearFocus()
                  viewModel.pushCurrentBranch()
                },
                enabled = !state.isBusy,
                modifier = Modifier.testTag("push_button"),
              ) {
                val ahead = status?.aheadCount ?: 0
                Text(if (ahead > 0) "Push ($ahead)" else "Push")
              }
            }
          }
        }
      }

      // Staged Files
      val stagedList = status?.staged.orEmpty()
      item {
        SectionHeaderRow(
          title = "Staged (${stagedList.size})",
          actionLabel = if (stagedList.isNotEmpty()) "Unstage All" else null,
          onAction = { viewModel.unstageAll() },
        )
      }
      if (stagedList.isEmpty()) {
        item {
          Text(
            "No staged files.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        }
      } else {
        itemsIndexed(stagedList, key = { idx, file -> "staged_${idx}_${file.path}" }) { _, file ->
          ChangedFileRow(
            file = file,
            actionIcon = Icons.Filled.RemoveCircleOutline,
            actionDescription = "Unstage",
            onAction = { viewModel.unstageFile(file) },
          )
        }
      }

      // Unstaged & Untracked Files
      val unstagedList = (status?.unstaged.orEmpty() + status?.untracked.orEmpty())
      item {
        SectionHeaderRow(
          title = "Working Tree (${unstagedList.size})",
          actionLabel = if (unstagedList.isNotEmpty()) "Stage All" else null,
          onAction = { viewModel.stageAll() },
        )
      }
      if (unstagedList.isEmpty()) {
        item {
          Text(
            "Working tree clean.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        }
      } else {
        itemsIndexed(unstagedList, key = { idx, file -> "unstaged_${idx}_${file.path}" }) { _, file ->
          ChangedFileRow(
            file = file,
            actionIcon = Icons.Filled.AddCircleOutline,
            actionDescription = "Stage",
            onAction = { viewModel.stageFile(file) },
            onUndo = { pendingUndoFile = file },
          )
        }
      }

      // Diff Viewer
      val activeDiff = if (showStagedDiff) state.stagedDiff else state.unstagedDiff
      item {
        Spacer(Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Diff Preview (+${activeDiff.totalAdditions} / -${activeDiff.totalDeletions})",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { showStagedDiff = false }) {
              Text(
                "Unstaged",
                color = if (!showStagedDiff) MaterialTheme.colorScheme.primary else ext.textMuted,
              )
            }
            TextButton(onClick = { showStagedDiff = true }) {
              Text(
                "Staged",
                color = if (showStagedDiff) MaterialTheme.colorScheme.primary else ext.textMuted,
              )
            }
          }
        }
      }

      itemsIndexed(
        activeDiff.files,
        key = { idx, fileDiff -> "diff_${idx}_${fileDiff.isStaged}_${fileDiff.filePath}" },
      ) { _, fileDiff ->
        DiffFileCard(
          fileDiff = fileDiff,
          advancedMode = state.advancedMode,
          onStageHunk = { hunk -> viewModel.stageHunk(fileDiff.filePath, hunk) },
        )
      }
    }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
    )
  }

  // Undo confirmation dialog
  pendingUndoFile?.let { file ->
    DestructiveConfirmDialog(
      title = "Discard local changes?",
      consequence = "This will permanently discard uncommitted changes to '${file.path}'.",
      confirmLabel = "Discard",
      onConfirm = {
        viewModel.undoChanges(listOf(file.path))
        pendingUndoFile = null
      },
      onDismiss = { pendingUndoFile = null },
    )
  }

  // SAF Import Structure Preview Dialog
  state.importPreview?.let { previewItems ->
    AlertDialog(
      onDismissRequest = { viewModel.dismissImportPreview() },
      icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
      title = { Text("Import ${previewItems.size} File(s)?") },
      text = {
        Column(modifier = Modifier.heightIn(max = 380.dp)) {
          val rootFolderName = state.importRootFolderName
          if (rootFolderName != null) {
            Text(
              "Choose how the selected folder is imported into '${state.activeRepository?.name}':",
              style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            ImportRootFolderOption(
              title = "Contents only",
              subtitle = "Import only what is inside '$rootFolderName' (files land at the repository root).",
              selected = !state.importIncludeRootFolder,
              onClick = { viewModel.setImportIncludeRootFolder(false) },
              modifier = Modifier.testTag("changes_import_contents_only"),
            )
            Spacer(Modifier.height(6.dp))
            ImportRootFolderOption(
              title = "Keep '$rootFolderName' folder",
              subtitle = "Import everything inside a '$rootFolderName/' folder.",
              selected = state.importIncludeRootFolder,
              onClick = { viewModel.setImportIncludeRootFolder(true) },
              modifier = Modifier.testTag("changes_import_keep_root"),
            )
            Spacer(Modifier.height(10.dp))
            Text(
              "${previewItems.size} file(s) will be imported and staged:",
              style = MaterialTheme.typography.labelMedium,
              color = ext.textMuted,
            )
          } else {
            Text(
              "Directory structure will be preserved inside '${state.activeRepository?.name}' and staged for commit.",
              style = MaterialTheme.typography.bodyMedium,
            )
          }
          Spacer(Modifier.height(8.dp))
          LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(previewItems, key = { idx, item -> "preview_${idx}_${item.relativeDestinationPath}" }) { _, item ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = item.relativeDestinationPath,
                  style = MaterialTheme.typography.labelSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                if (item.willOverwrite) {
                  Text("overwrite", style = MaterialTheme.typography.labelSmall, color = ext.modified)
                } else if (item.exceedsSizeLimit) {
                  Text(">50MB skip", style = MaterialTheme.typography.labelSmall, color = ext.removed)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = { viewModel.confirmImportAndStage() },
          enabled = !state.isBusy,
          modifier = Modifier.testTag("confirm_saf_import"),
        ) {
          Text("Import & Stage")
        }
      },
      dismissButton = {
        TextButton(onClick = { viewModel.dismissImportPreview() }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun SectionHeaderRow(
  title: String,
  actionLabel: String?,
  onAction: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (actionLabel != null) {
      TextButton(onClick = onAction) { Text(actionLabel) }
    }
  }
}

@Composable
private fun ChangedFileRow(
  file: ChangedFile,
  actionIcon: androidx.compose.ui.graphics.vector.ImageVector,
  actionDescription: String,
  onAction: () -> Unit,
  onUndo: (() -> Unit)? = null,
) {
  GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = file.path,
          style = MaterialTheme.typography.labelMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        ChangeStatusBadge(file.type, file.isStaged)
      }
      if (onUndo != null) {
        IconButton(onClick = onUndo) {
          Icon(
            imageVector = Icons.Filled.Undo,
            contentDescription = "Discard changes",
            tint = GitFlowPalette.colors.removed,
          )
        }
      }
      IconButton(onClick = onAction) {
        Icon(
          imageVector = actionIcon,
          contentDescription = actionDescription,
          tint = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}
