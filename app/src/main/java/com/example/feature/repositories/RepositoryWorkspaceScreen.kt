package com.example.feature.repositories

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.BranchBadge
import com.example.core.designsystem.ChangeStatusBadge
import com.example.core.designsystem.DestructiveConfirmDialog
import com.example.core.designsystem.DiffFileCard
import com.example.core.designsystem.GitFlowErrorCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.core.designsystem.ImportRootFolderOption
import com.example.domain.models.GitFile

@Composable
fun RepositoryWorkspaceScreen(
  repoId: String,
  initialTab: Int = 0,
  viewModel: RepositoriesViewModel,
  onBack: () -> Unit,
  onOpenChanges: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors

  LaunchedEffect(repoId) { viewModel.openRepositoryWorkspace(repoId) }

  BackHandler {
    if (state.editingFilePath != null) {
      viewModel.closeEditor()
    } else if (state.currentDir.isNotBlank()) {
      viewModel.navigateUpDirectory()
    } else {
      onBack()
    }
  }

  var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) }
  var showNewFileDialog by remember { mutableStateOf(false) }
  var showNewFolderDialog by remember { mutableStateOf(false) }
  var showRenameDialog by remember { mutableStateOf<String?>(null) }
  var showDeleteConfirm by remember { mutableStateOf(false) }

  val snackbarHostState = remember { SnackbarHostState() }

  DisposableEffect(Unit) {
    onDispose { viewModel.dismissMessages() }
  }

  LaunchedEffect(state.feedback) {
    val msg = state.feedback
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

  val repo = state.openRepo

  Box(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("workspace_screen")) {
    Column(modifier = Modifier.fillMaxSize()) {
    // Top Repository Header
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(ext.surfaceSubtle)
          .padding(horizontal = 8.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("workspace_back_btn")) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to repositories")
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = repo?.name ?: "Loading...",
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          BranchBadge(
            branchName = state.status?.currentBranch ?: repo?.currentBranch ?: "main",
            ahead = state.status?.aheadCount ?: 0,
            behind = state.status?.behindCount ?: 0,
            onClick = { activeTab = 2 },
          )
          val pending = state.status?.totalPendingCount ?: 0
          if (pending > 0) {
            Text(
              text = "$pending change(s)",
              style = MaterialTheme.typography.labelSmall,
              color = ext.modified,
              modifier = Modifier.clickable { onOpenChanges() },
            )
          }
        }
      }
      IconButton(onClick = { viewModel.refreshWorkspace() }) {
        Icon(Icons.Filled.Refresh, contentDescription = "Refresh workspace")
      }
    }

    // Quick Action Bar
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(ext.surfaceElevated)
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedButton(onClick = onOpenChanges) {
        Text("Commit (${state.status?.totalPendingCount ?: 0})")
      }
      OutlinedButton(onClick = { viewModel.pull() }, enabled = !state.isBusy) {
        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Pull")
      }
      OutlinedButton(onClick = { viewModel.push() }, enabled = !state.isBusy) {
        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        val ahead = state.status?.aheadCount ?: 0
        Text(if (ahead > 0) "Push ($ahead)" else "Push")
      }
      if (state.advancedMode) {
        OutlinedButton(onClick = { viewModel.fetch() }, enabled = !state.isBusy) {
          Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Fetch")
        }
      }
      OutlinedButton(onClick = { folderPicker.launch(null) }) {
        Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Upload Folder")
      }
    }

    val tabs = buildList {
      add("Files")
      add("Commits")
      add("Branches${if (state.conflicts.isNotEmpty()) " (${state.conflicts.size}!)" else ""}")
      add("GitHub")
      add("Config")
    }
    ScrollableTabRow(
      selectedTabIndex = activeTab.coerceIn(0, tabs.lastIndex),
      containerColor = ext.surfaceSubtle,
      edgePadding = 8.dp,
    ) {
      tabs.forEachIndexed { idx, title ->
        Tab(
          selected = activeTab == idx,
          onClick = {
            activeTab = idx
            if (idx == 3) viewModel.loadGitHubRepoFeatures()
          },
          text = { Text(title) },
        )
      }
    }

    if (state.isBusy) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    state.error?.let { err ->
      Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        GitFlowErrorCard(error = err, onDismiss = { viewModel.dismissMessages() })
      }
    }
    state.feedback?.let { msg ->
      GitFlowPanel(
        borderColor = ext.added.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(msg, style = MaterialTheme.typography.bodyMedium, color = ext.added, modifier = Modifier.weight(1f))
          TextButton(onClick = { viewModel.dismissMessages() }) { Text("OK") }
        }
      }
    }

    // Inline Text File Editor overlay when editing a file
    if (state.editingFilePath != null) {
      Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = state.editingFilePath!!,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { viewModel.closeEditor() }) { Text("Cancel") }
            Button(
              onClick = { viewModel.saveEditedFile() },
              modifier = Modifier.testTag("save_edited_file_btn"),
            ) {
              Text("Save")
            }
          }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
          value = state.editingFileContent,
          onValueChange = viewModel::updateEditingContent,
          textStyle = MaterialTheme.typography.labelMedium,
          modifier = Modifier.fillMaxSize().testTag("file_editor_textfield"),
        )
      }
    } else {
      when (activeTab) {
        0 ->
          FileBrowserPanel(
            currentDir = state.currentDir,
            files = state.files,
            selectedPaths = state.selectedPaths,
            onNavigateUp = { viewModel.navigateUpDirectory() },
            onOpenEntry = { file ->
              if (file.isDirectory) viewModel.navigateDirectory(file.relativePath)
              else viewModel.openFileForEditing(file.relativePath)
            },
            onToggleSelect = { viewModel.toggleFileSelection(it.relativePath) },
            onNewFile = { showNewFileDialog = true },
            onNewFolder = { showNewFolderDialog = true },
            onImportFiles = { filePicker.launch(arrayOf("*/*")) },
            onImportFolder = { folderPicker.launch(null) },
            onRenameSelected = {
              state.selectedPaths.firstOrNull()?.let { showRenameDialog = it }
            },
            onDeleteSelected = { showDeleteConfirm = true },
            onHistoryFile = { file -> viewModel.loadFileHistory(file.relativePath) },
            onBlameFile = { file -> viewModel.loadBlame(file.relativePath) },
          )
        1 -> CommitsPanel(state = state, viewModel = viewModel)
        2 -> BranchesAndConflictsPanel(state = state, viewModel = viewModel)
        3 -> RepoGitHubPanel(state = state, viewModel = viewModel)
        4 -> RepoSettingsPanel(state = state, viewModel = viewModel)
      }
    }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
    )
  }

  if (showNewFileDialog) {
    SingleInputDialog(
      title = "New File",
      label = "File name (e.g. notes.md)",
      confirmLabel = "Create",
      onConfirm = {
        showNewFileDialog = false
        viewModel.createNewFile(it)
      },
      onDismiss = { showNewFileDialog = false },
    )
  }

  if (showNewFolderDialog) {
    SingleInputDialog(
      title = "New Folder",
      label = "Folder name",
      confirmLabel = "Create",
      onConfirm = {
        showNewFolderDialog = false
        viewModel.createDirectory(it)
      },
      onDismiss = { showNewFolderDialog = false },
    )
  }

  showRenameDialog?.let { oldPath ->
    SingleInputDialog(
      title = "Rename Entry",
      label = "New name",
      initialValue = oldPath.substringAfterLast('/'),
      confirmLabel = "Rename",
      onConfirm = { newName ->
        showRenameDialog = null
        viewModel.renameEntry(oldPath, newName)
      },
      onDismiss = { showRenameDialog = null },
    )
  }

  if (showDeleteConfirm) {
    DestructiveConfirmDialog(
      title = "Delete ${state.selectedPaths.size} item(s)?",
      consequence = "Selected files or folders will be deleted from the working directory.",
      confirmLabel = "Delete",
      onConfirm = {
        showDeleteConfirm = false
        viewModel.deleteSelectedEntries()
      },
      onDismiss = { showDeleteConfirm = false },
    )
  }

  state.importPreview?.let { items ->
    AlertDialog(
      onDismissRequest = { viewModel.dismissImportPreview() },
      title = { Text("Import ${items.size} File(s)?") },
      text = {
        Column(modifier = Modifier.heightIn(max = 380.dp)) {
          val rootFolderName = state.importRootFolderName
          if (rootFolderName != null) {
            val importLocation =
              if (state.currentDir.isBlank()) "the repository root" else "the '${state.currentDir}' folder"
            Text(
              "Choose how the selected folder is imported into $importLocation:",
              style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            ImportRootFolderOption(
              title = "Contents only",
              subtitle = "Import only what is inside '$rootFolderName' (no '$rootFolderName/' subfolder).",
              selected = !state.importIncludeRootFolder,
              onClick = { viewModel.setImportIncludeRootFolder(false) },
              modifier = Modifier.testTag("workspace_import_contents_only"),
            )
            Spacer(Modifier.height(6.dp))
            ImportRootFolderOption(
              title = "Keep '$rootFolderName' folder",
              subtitle = "Import everything inside a '$rootFolderName/' folder.",
              selected = state.importIncludeRootFolder,
              onClick = { viewModel.setImportIncludeRootFolder(true) },
              modifier = Modifier.testTag("workspace_import_keep_root"),
            )
            Spacer(Modifier.height(10.dp))
            Text(
              "${items.size} file(s) will be imported and staged:",
              style = MaterialTheme.typography.labelMedium,
              color = ext.textMuted,
            )
          } else {
            Text(
              "Files will keep their folder structure and be staged automatically.",
              style = MaterialTheme.typography.bodyMedium,
            )
          }
          Spacer(Modifier.height(8.dp))
          LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(items, key = { idx, item -> "ws_import_${idx}_${item.relativeDestinationPath}" }) { _, item ->
              Text(
                text = item.relativeDestinationPath + if (item.willOverwrite) " (overwrite)" else "",
                style = MaterialTheme.typography.labelSmall,
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = { viewModel.confirmImportIntoWorkspace() },
          enabled = !state.isBusy,
        ) {
          Text("Import & Stage")
        }
      },
      dismissButton = {
        TextButton(onClick = { viewModel.dismissImportPreview() }) { Text("Cancel") }
      },
    )
  }

  // Blame dialog
  state.blameFilePath?.let { path ->
    AlertDialog(
      onDismissRequest = { viewModel.closeBlame() },
      modifier = Modifier.testTag("blame_dialog"),
      title = {
        Text(
          "Blame: $path",
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      },
      text = {
        when {
          state.isLoadingBlame ->
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          state.blameLines.isEmpty() ->
            Text(
              "No blame data available for this file.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
          else ->
            LazyColumn(
              modifier = Modifier.heightIn(max = 420.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              itemsIndexed(
                state.blameLines,
                key = { idx, line -> "blame_${idx}_${line.lineNumber}" },
              ) { _, line ->
                Column(
                  modifier =
                    Modifier.fillMaxWidth()
                      .clickable { viewModel.inspectCommitDiff(line.commitSha) }
                      .padding(vertical = 2.dp),
                ) {
                  Text(
                    text = "${line.shortSha} · ${line.authorName} · line ${line.lineNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = line.content,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
        }
      },
      confirmButton = { TextButton(onClick = { viewModel.closeBlame() }) { Text("Close") } },
    )
  }

  // File history dialog
  state.fileHistoryPath?.let { path ->
    AlertDialog(
      onDismissRequest = { viewModel.closeFileHistory() },
      modifier = Modifier.testTag("file_history_dialog"),
      title = {
        Text(
          "History: $path",
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      },
      text = {
        if (state.fileHistory.isEmpty()) {
          Text(
            "No commits found for this file.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        } else {
          LazyColumn(
            modifier = Modifier.heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            itemsIndexed(
              state.fileHistory,
              key = { idx, commit -> "fhist_${idx}_${commit.sha}" },
            ) { _, commit ->
              GitFlowPanel(
                modifier = Modifier.fillMaxWidth(),
                onClick = { viewModel.inspectCommitDiff(commit.sha) },
              ) {
                Text(
                  text = commit.message,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${commit.shortSha} · ${commit.authorName}",
                  style = MaterialTheme.typography.labelSmall,
                  color = ext.textMuted,
                )
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { viewModel.closeFileHistory() }) { Text("Close") } },
    )
  }

  // Commit diff dialog (also opened from blame / file history)
  val selectedCommitDiff = state.selectedCommitDiff
  val selectedCommitSha = state.selectedCommitSha
  if (selectedCommitDiff != null && selectedCommitSha != null) {
    AlertDialog(
      onDismissRequest = { viewModel.closeCommitDiff() },
      modifier = Modifier.testTag("commit_diff_dialog"),
      title = { Text("Commit ${selectedCommitSha.take(7)}") },
      text = {
        LazyColumn(
          modifier = Modifier.heightIn(max = 360.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          itemsIndexed(
            selectedCommitDiff.files,
            key = { idx, fileDiff -> "cdiff_${idx}_${fileDiff.filePath}" },
          ) { _, fileDiff ->
            DiffFileCard(fileDiff = fileDiff, advancedMode = false)
          }
        }
      },
      confirmButton = { TextButton(onClick = { viewModel.closeCommitDiff() }) { Text("Close") } },
    )
  }
}

@Composable
private fun FileBrowserPanel(
  currentDir: String,
  files: List<GitFile>,
  selectedPaths: Set<String>,
  onNavigateUp: () -> Unit,
  onOpenEntry: (GitFile) -> Unit,
  onToggleSelect: (GitFile) -> Unit,
  onNewFile: () -> Unit,
  onNewFolder: () -> Unit,
  onImportFiles: () -> Unit,
  onImportFolder: () -> Unit,
  onRenameSelected: () -> Unit,
  onDeleteSelected: () -> Unit,
  onHistoryFile: (GitFile) -> Unit,
  onBlameFile: (GitFile) -> Unit,
) {
  val ext = GitFlowPalette.colors
  Column(modifier = Modifier.fillMaxSize()) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = if (currentDir.isBlank()) "/" else "/$currentDir",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.weight(1f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Row {
        IconButton(onClick = onNewFile, modifier = Modifier.testTag("browser_new_file")) {
          Icon(Icons.Filled.NoteAdd, contentDescription = "New file")
        }
        IconButton(onClick = onNewFolder, modifier = Modifier.testTag("browser_new_folder")) {
          Icon(Icons.Filled.CreateNewFolder, contentDescription = "New folder")
        }
        IconButton(onClick = onImportFiles, modifier = Modifier.testTag("browser_import_files")) {
          Icon(Icons.Filled.UploadFile, contentDescription = "Import files")
        }
        if (selectedPaths.size == 1) {
          IconButton(onClick = onRenameSelected) {
            Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename selected")
          }
        }
        if (selectedPaths.isNotEmpty()) {
          IconButton(onClick = onDeleteSelected) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = ext.removed)
          }
        }
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (currentDir.isNotBlank()) {
        item {
          GitFlowPanel(modifier = Modifier.fillMaxWidth(), onClick = onNavigateUp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Folder, contentDescription = "Parent directory", tint = MaterialTheme.colorScheme.primary)
              Spacer(Modifier.width(10.dp))
              Text("..", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
      if (files.isEmpty()) {
        item {
          GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
            Text("Empty directory", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
              "Create a file, create a folder, or import files/folders via Storage Access Framework.",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(onClick = onImportFiles) { Text("Import Files") }
              OutlinedButton(onClick = onImportFolder) { Text("Import Folder") }
            }
          }
        }
      } else {
        itemsIndexed(files, key = { idx, file -> "file_${idx}_${file.relativePath}" }) { _, file ->
          val isSelected = file.relativePath in selectedPaths
          GitFlowPanel(
            modifier = Modifier.fillMaxWidth().testTag("file_row_${file.name}"),
            borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border,
            onClick = { onOpenEntry(file) },
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
              IconButton(
                onClick = { onToggleSelect(file) },
                modifier = Modifier.size(32.dp),
              ) {
                Icon(
                  imageVector =
                    if (isSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                  contentDescription = "Select ${file.name}",
                  tint = if (isSelected) MaterialTheme.colorScheme.primary else ext.textMuted,
                )
              }
              Spacer(Modifier.width(6.dp))
              Icon(
                imageVector =
                  if (file.isDirectory) Icons.Filled.Folder
                  else Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = if (file.isDirectory) "Folder" else "File",
                tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else ext.textMuted,
                modifier = Modifier.size(20.dp),
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = file.name,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (!file.isDirectory) {
                  Text(
                    text = "${file.sizeBytes} bytes",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                  )
                }
              }
              if (!file.isDirectory) {
                IconButton(
                  onClick = { onHistoryFile(file) },
                  modifier = Modifier.size(32.dp).testTag("file_history_${file.name}"),
                ) {
                  Icon(Icons.Filled.History, contentDescription = "File history", tint = ext.textMuted)
                }
                IconButton(
                  onClick = { onBlameFile(file) },
                  modifier = Modifier.size(32.dp).testTag("file_blame_${file.name}"),
                ) {
                  Icon(Icons.Filled.Person, contentDescription = "Blame", tint = ext.textMuted)
                }
              }
              file.changeStatus?.let { ChangeStatusBadge(it) }
            }
          }
        }
      }
    }
  }
}

@Composable
fun SingleInputDialog(
  title: String,
  label: String,
  initialValue: String = "",
  confirmLabel: String,
  onConfirm: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var value by remember { mutableStateOf(initialValue) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("single_input_field"),
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(value) },
        enabled = value.isNotBlank(),
        modifier = Modifier.testTag("single_input_confirm"),
      ) {
        Text(confirmLabel)
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
