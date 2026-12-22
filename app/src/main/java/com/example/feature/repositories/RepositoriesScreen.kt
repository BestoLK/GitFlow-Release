package com.example.feature.repositories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import com.example.core.designsystem.DestructiveConfirmDialog
import com.example.core.designsystem.GitFlowErrorCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.domain.models.CreateGitHubRepoRequest
import com.example.domain.models.GitHubRepo
import com.example.domain.models.Repository

@Composable
fun RepositoriesScreen(
  viewModel: RepositoriesViewModel,
  initialShowCreateDialog: Boolean = false,
  initialShowCloneDialog: Boolean = false,
  onClearInitialDialogs: () -> Unit = {},
  onOpenWorkspace: (String) -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors

  var selectedTab by remember { mutableIntStateOf(0) }
  var showCreateLocalDialog by remember { mutableStateOf(false) }
  var showCloneDialog by remember { mutableStateOf(false) }
  var showImportPathDialog by remember { mutableStateOf(false) }
  var showCreateGitHubDialog by remember { mutableStateOf(false) }
  var pendingDeleteLocal by remember { mutableStateOf<Repository?>(null) }
  var pendingDeleteGitHub by remember { mutableStateOf<GitHubRepo?>(null) }
  var searchQuery by remember { mutableStateOf("") }

  DisposableEffect(Unit) {
    onDispose { viewModel.dismissMessages() }
  }

  LaunchedEffect(initialShowCreateDialog, initialShowCloneDialog) {
    if (initialShowCreateDialog) {
      showCreateLocalDialog = true
      onClearInitialDialogs()
    }
    if (initialShowCloneDialog) {
      showCloneDialog = true
      onClearInitialDialogs()
    }
  }

  Column(modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("repositories_screen")) {
    TabRow(selectedTabIndex = selectedTab, containerColor = ext.surfaceSubtle) {
      Tab(
        selected = selectedTab == 0,
        onClick = { selectedTab = 0 },
        text = { Text("On Device (${state.localRepos.size})") },
      )
      Tab(
        selected = selectedTab == 1,
        onClick = {
          selectedTab = 1
          if (state.hasActiveGitHubAccount && state.gitHubRepos.isEmpty()) {
            viewModel.loadMyGitHubRepositories()
          }
        },
        text = { Text("GitHub") },
      )
    }

    if (state.isBusy) {
      if (state.cloneProgressText != null) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
          Text(
            text = "${state.cloneProgressText} (${state.cloneProgressPercent}%)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
          LinearProgressIndicator(
            progress = { (state.cloneProgressPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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

      if (selectedTab == 0) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { showCreateLocalDialog = true },
              modifier = Modifier.weight(1f).testTag("new_local_repo_btn"),
            ) {
              Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("New")
            }
            OutlinedButton(
              onClick = { showCloneDialog = true },
              modifier = Modifier.weight(1f).testTag("clone_repo_btn"),
            ) {
              Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Clone")
            }
            OutlinedButton(
              onClick = { showImportPathDialog = true },
              modifier = Modifier.weight(1f).testTag("import_existing_btn"),
            ) {
              Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Import")
            }
          }
        }

        if (state.localRepos.isEmpty()) {
          item {
            GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
              Text("No repositories on device", style = MaterialTheme.typography.titleMedium)
              Spacer(Modifier.height(4.dp))
              Text(
                "Tap New to initialize a Git repo, Clone to download from GitHub, or Import an existing .git folder.",
                style = MaterialTheme.typography.bodyMedium,
                color = ext.textMuted,
              )
            }
          }
        } else {
          items(state.localRepos, key = { it.id }) { repo ->
            GitFlowPanel(
              modifier = Modifier.fillMaxWidth().testTag("repo_card_${repo.name}"),
              onClick = { onOpenWorkspace(repo.id) },
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = repo.owner?.let { "$it/${repo.name}" } ?: repo.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Spacer(Modifier.height(4.dp))
                  Text(
                    text = repo.remoteUrl ?: "Local-only repository",
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(Modifier.width(8.dp))
                BranchBadge(branchName = repo.currentBranch)
                IconButton(onClick = { pendingDeleteLocal = repo }) {
                  Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "Remove repository",
                    tint = ext.textMuted,
                  )
                }
              }
            }
          }
        }
      } else {
        // GitHub Remote Tab
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = searchQuery,
              onValueChange = { searchQuery = it },
              placeholder = { Text("Search GitHub repositories...") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { viewModel.searchGitHubRepositories(searchQuery) }) {
              Icon(Icons.Filled.Search, contentDescription = "Search GitHub")
            }
          }
        }
        item {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { viewModel.loadMyGitHubRepositories() },
              enabled = state.hasActiveGitHubAccount,
              modifier = Modifier.weight(1f),
            ) {
              Text("My Repos")
            }
            OutlinedButton(
              onClick = { showCreateGitHubDialog = true },
              enabled = state.hasActiveGitHubAccount,
              modifier = Modifier.weight(1f).testTag("create_github_repo_btn"),
            ) {
              Text("New GitHub Repo")
            }
          }
        }

        val displayed =
          if (searchQuery.isNotBlank() && state.searchResults.isNotEmpty()) state.searchResults
          else state.gitHubRepos
        if (displayed.isEmpty()) {
          item {
            GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
              Text(
                text =
                  if (state.hasActiveGitHubAccount) "Tap 'My Repos' or search above to browse GitHub repositories."
                  else "Connect your GitHub account in Settings to list, create, and delete your GitHub repos, or search public repos above.",
                style = MaterialTheme.typography.bodyMedium,
                color = ext.textMuted,
              )
            }
          }
        } else {
          items(displayed, key = { it.id }) { ghRepo ->
            GitHubRepoCard(
              repo = ghRepo,
              canDelete = state.hasActiveGitHubAccount,
              onClone = {
                viewModel.cloneRepository(
                  url = ghRepo.cloneUrl,
                  customName = ghRepo.name,
                  ownerHint = ghRepo.ownerLogin,
                  isPrivate = ghRepo.isPrivate,
                )
              },
              onDelete = { pendingDeleteGitHub = ghRepo },
            )
          }
        }
      }
    }
  }

  if (showCreateLocalDialog) {
    CreateLocalRepoDialog(
      onCreate = { name, branch, readme ->
        showCreateLocalDialog = false
        viewModel.createLocalRepository(name, branch, readme)
      },
      onDismiss = { showCreateLocalDialog = false },
    )
  }

  if (showCloneDialog) {
    CloneRepoDialog(
      onClone = { url, name ->
        showCloneDialog = false
        viewModel.cloneRepository(url, name)
      },
      onDismiss = { showCloneDialog = false },
    )
  }

  if (showImportPathDialog) {
    ImportLocalPathDialog(
      onImport = { path ->
        showImportPathDialog = false
        viewModel.importExistingLocalRepository(path)
      },
      onDismiss = { showImportPathDialog = false },
    )
  }

  if (showCreateGitHubDialog) {
    CreateGitHubRepoDialog(
      onCreate = { req, cloneNow ->
        showCreateGitHubDialog = false
        viewModel.createGitHubRepository(req, cloneNow)
      },
      onDismiss = { showCreateGitHubDialog = false },
    )
  }

  pendingDeleteLocal?.let { repo ->
    DestructiveConfirmDialog(
      title = "Delete '${repo.name}'?",
      consequence = "This removes the repository from GitFlow and deletes its local files from your device.",
      confirmLabel = "Delete",
      onConfirm = {
        viewModel.deleteLocalRepository(repo, deleteFilesFromDisk = true)
        pendingDeleteLocal = null
      },
      onDismiss = { pendingDeleteLocal = null },
    )
  }

  pendingDeleteGitHub?.let { gh ->
    DestructiveConfirmDialog(
      title = "Delete GitHub repo '${gh.fullName}'?",
      consequence = "This permanently deletes the remote repository on GitHub and cannot be undone.",
      confirmLabel = "Delete on GitHub",
      onConfirm = {
        viewModel.deleteGitHubRepository(gh)
        pendingDeleteGitHub = null
      },
      onDismiss = { pendingDeleteGitHub = null },
    )
  }
}

@Composable
private fun GitHubRepoCard(
  repo: GitHubRepo,
  canDelete: Boolean,
  onClone: () -> Unit,
  onDelete: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
      Icon(
        imageVector = if (repo.isPrivate) Icons.Filled.Lock else Icons.Filled.Public,
        contentDescription = if (repo.isPrivate) "Private" else "Public",
        tint = if (repo.isPrivate) ext.modified else ext.added,
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = repo.fullName,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.weight(1f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "★ ${repo.starsCount}",
        style = MaterialTheme.typography.labelSmall,
        color = ext.textMuted,
      )
    }
    if (repo.description.isNotBlank()) {
      Spacer(Modifier.height(4.dp))
      Text(
        text = repo.description,
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = onClone) { Text("Clone") }
      if (canDelete) {
        TextButton(onClick = onDelete) { Text("Delete", color = ext.removed) }
      }
    }
  }
}

@Composable
private fun CreateLocalRepoDialog(
  onCreate: (String, String, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var branch by remember { mutableStateOf("main") }
  var initReadme by remember { mutableStateOf(true) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Local Repository") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Repository name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_repo_name_input"),
        )
        OutlinedTextField(
          value = branch,
          onValueChange = { branch = it },
          label = { Text("Default branch") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = initReadme, onCheckedChange = { initReadme = it })
          Text("Initialize with README.md")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onCreate(name, branch, initReadme) },
        enabled = name.isNotBlank(),
        modifier = Modifier.testTag("confirm_create_repo"),
      ) {
        Text("Create")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun CloneRepoDialog(
  onClone: (String, String) -> Unit,
  onDismiss: () -> Unit,
) {
  var url by remember { mutableStateOf("") }
  var name by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Clone Repository") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = url,
          onValueChange = { url = it },
          label = { Text("HTTPS Git URL") },
          placeholder = { Text("https://github.com/owner/repo.git") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("clone_url_input"),
        )
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Local folder name (optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onClone(url, name) },
        enabled = url.isNotBlank(),
        modifier = Modifier.testTag("confirm_clone_repo"),
      ) {
        Text("Clone")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun ImportLocalPathDialog(
  onImport: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var path by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Import Existing Git Repository") },
    text = {
      OutlinedTextField(
        value = path,
        onValueChange = { path = it },
        label = { Text("Local repository path") },
        placeholder = { Text("/data/user/0/.../repo") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(onClick = { onImport(path) }, enabled = path.isNotBlank()) { Text("Import") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun CreateGitHubRepoDialog(
  onCreate: (CreateGitHubRepoRequest, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var desc by remember { mutableStateOf("") }
  var isPrivate by remember { mutableStateOf(true) }
  var autoInit by remember { mutableStateOf(true) }
  var gitignore by remember { mutableStateOf("Android") }
  var license by remember { mutableStateOf("apache-2.0") }
  var cloneNow by remember { mutableStateOf(true) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create GitHub Repository") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Repository name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = desc,
          onValueChange = { desc = it },
          label = { Text("Description") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = gitignore,
            onValueChange = { gitignore = it },
            label = { Text(".gitignore") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = license,
            onValueChange = { license = it },
            label = { Text("License") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = isPrivate, onCheckedChange = { isPrivate = it })
          Text("Private repository")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = autoInit, onCheckedChange = { autoInit = it })
          Text("Initialize with README")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = cloneNow, onCheckedChange = { cloneNow = it })
          Text("Clone to device immediately")
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onCreate(
            CreateGitHubRepoRequest(
              name = name,
              description = desc,
              isPrivate = isPrivate,
              autoInit = autoInit,
              gitignoreTemplate = gitignore.takeIf { it.isNotBlank() },
              licenseTemplate = license.takeIf { it.isNotBlank() },
            ),
            cloneNow,
          )
        },
        enabled = name.isNotBlank(),
      ) {
        Text("Create")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
