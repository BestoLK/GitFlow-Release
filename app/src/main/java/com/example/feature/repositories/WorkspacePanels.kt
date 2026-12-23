package com.example.feature.repositories

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.BranchBadge
import com.example.core.designsystem.CommitGraphRail
import com.example.core.designsystem.CommitHashPill
import com.example.core.designsystem.DestructiveConfirmDialog
import com.example.core.designsystem.DiffFileCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.domain.models.GitBranch
import com.example.domain.models.GitCommit
import com.example.domain.models.GitReflogEntry
import com.example.domain.models.MergeConflictFile
import com.example.domain.models.RebaseActionType
import com.example.domain.models.RebaseStep
import com.example.domain.models.ResetMode
import java.text.DateFormat
import java.util.Date

@Composable
fun CommitsPanel(
  state: RepositoriesUiState,
  viewModel: RepositoriesViewModel,
) {
  val ext = GitFlowPalette.colors
  var pendingResetCommit by remember { mutableStateOf<Pair<GitCommit, ResetMode>?>(null) }
  var showRebaseDialog by remember { mutableStateOf(false) }
  var showReflogDialog by remember { mutableStateOf(false) }
  var pendingUndo by remember { mutableStateOf(false) }
  var pendingRestoreReflog by remember { mutableStateOf<GitReflogEntry?>(null) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (state.reflog.isNotEmpty()) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { pendingUndo = true },
            modifier = Modifier.weight(1f).testTag("undo_last_operation_btn"),
          ) {
            Text("Undo Last Operation")
          }
          OutlinedButton(
            onClick = { showReflogDialog = true },
            modifier = Modifier.weight(1f).testTag("view_reflog_btn"),
          ) {
            Text("Reflog (${state.reflog.size})")
          }
        }
      }
    }

    if (state.advancedMode && state.commits.size >= 2) {
      item {
        OutlinedButton(
          onClick = { showRebaseDialog = true },
          modifier = Modifier.fillMaxWidth().testTag("interactive_rebase_btn"),
        ) {
          Text("Interactive Rebase (Last ${minOf(5, state.commits.size - 1)} Commits)")
        }
      }
    }

    if (state.commits.isEmpty()) {
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("No commits yet", style = MaterialTheme.typography.titleMedium)
          Text(
            "Stage files and create your first commit in the Changes tab.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        }
      }
    } else {
      itemsIndexed(state.commits, key = { idx, commit -> "commit_${idx}_${commit.sha}" }) { _, commit ->
        GitFlowPanel(
          modifier = Modifier.fillMaxWidth(),
          onClick = { viewModel.inspectCommitDiff(commit.sha) },
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.advancedMode) {
              CommitGraphRail(
                laneIndex = (commit.parentShas.size - 1).coerceAtLeast(0),
                hasParent = commit.parentShas.isNotEmpty(),
                isMergeCommit = commit.parentShas.size > 1,
              )
              Spacer(Modifier.width(6.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                CommitHashPill(commit.shortSha)
                commit.refs.take(2).forEach { ref ->
                  BranchBadge(branchName = ref)
                }
              }
              Spacer(Modifier.height(4.dp))
              Text(
                text = commit.message,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(Modifier.height(2.dp))
              Text(
                text =
                  "${commit.authorName} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(commit.timestampMillis))}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
              )
            }
          }
          if (state.advancedMode) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              TextButton(onClick = { viewModel.cherryPick(commit.sha) }) { Text("Cherry-pick") }
              TextButton(onClick = { viewModel.revertCommit(commit.sha) }) { Text("Revert") }
              TextButton(onClick = { pendingResetCommit = commit to ResetMode.MIXED }) {
                Text("Reset")
              }
              TextButton(onClick = { pendingResetCommit = commit to ResetMode.HARD }) {
                Text("Hard Reset", color = ext.removed)
              }
            }
          }
        }
      }
    }
  }

  pendingResetCommit?.let { (commit, mode) ->
    DestructiveConfirmDialog(
      title = "Reset ($mode) to ${commit.shortSha}?",
      consequence =
        if (mode == ResetMode.HARD) {
          "HARD RESET discards all uncommitted local modifications and moves HEAD to '${commit.message}'. This cannot be undone."
        } else {
          "Moves current branch HEAD to '${commit.shortSha}' and updates staging index."
        },
      confirmLabel = "Reset $mode",
      onConfirm = {
        viewModel.resetTo(commit.sha, mode)
        pendingResetCommit = null
      },
      onDismiss = { pendingResetCommit = null },
    )
  }

  if (showRebaseDialog && state.commits.size >= 2) {
    val count = minOf(5, state.commits.size - 1)
    val upstreamSha = state.commits[count].sha
    val editableSteps = remember(state.commits) {
      mutableStateListOf(
        *state.commits
          .take(count)
          .reversed()
          .map {
            RebaseStep(
              commitSha = it.sha,
              shortSha = it.shortSha,
              originalMessage = it.message,
              action = RebaseActionType.PICK,
            )
          }
          .toTypedArray()
      )
    }
    AlertDialog(
      onDismissRequest = { showRebaseDialog = false },
      title = { Text("Interactive Rebase") },
      text = {
        LazyColumn(
          modifier = Modifier.heightIn(max = 320.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(editableSteps.size) { index ->
            val step = editableSteps[index]
            var menuOpen by remember { mutableStateOf(false) }
            GitFlowPanel(elevated = true) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "${step.shortSha} ${step.originalMessage}",
                  style = MaterialTheme.typography.labelMedium,
                  modifier = Modifier.weight(1f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                OutlinedButton(onClick = { menuOpen = true }) { Text(step.action.name) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                  RebaseActionType.entries.forEach { action ->
                    DropdownMenuItem(
                      text = { Text(action.name) },
                      onClick = {
                        menuOpen = false
                        editableSteps[index] = step.copy(action = action)
                      },
                    )
                  }
                }
              }
              if (step.action == RebaseActionType.REWORD) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                  value = step.newMessage,
                  onValueChange = { editableSteps[index] = step.copy(newMessage = it) },
                  label = { Text("New commit message") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showRebaseDialog = false
            viewModel.runInteractiveRebase(upstreamSha, editableSteps.toList())
          }
        ) {
          Text("Run Rebase")
        }
      },
      dismissButton = { TextButton(onClick = { showRebaseDialog = false }) { Text("Cancel") } },
    )
  }

  if (pendingUndo) {
    val top = state.reflog.firstOrNull()
    val previous = top?.oldSha ?: ""
    DestructiveConfirmDialog(
      title = "Undo last operation?",
      consequence =
        "Uses the Git reflog to move HEAD back to ${previous.take(7).ifBlank { "the previous state" }} " +
          "(previous entry: \"${top?.comment.orEmpty()}\"). Uncommitted changes will be discarded.",
      confirmLabel = "Undo",
      onConfirm = {
        pendingUndo = false
        viewModel.undoLastOperation()
      },
      onDismiss = { pendingUndo = false },
    )
  }

  pendingRestoreReflog?.let { entry ->
    DestructiveConfirmDialog(
      title = "Restore to ${entry.shortNewSha}?",
      consequence =
        "Hard-resets the current branch to ${entry.shortNewSha} (\"${entry.comment}\"). Uncommitted changes will be discarded. The current state stays reachable through the reflog.",
      confirmLabel = "Restore",
      onConfirm = {
        pendingRestoreReflog = null
        viewModel.restoreToReflog(entry.newSha)
      },
      onDismiss = { pendingRestoreReflog = null },
    )
  }

  if (showReflogDialog) {
    AlertDialog(
      onDismissRequest = { showReflogDialog = false },
      modifier = Modifier.testTag("reflog_dialog"),
      title = { Text("Reflog (HEAD)") },
      text = {
        LazyColumn(
          modifier = Modifier.heightIn(max = 380.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          itemsIndexed(state.reflog, key = { idx, entry -> "reflog_${idx}_${entry.newSha}" }) { _, entry ->
            GitFlowPanel(elevated = true, modifier = Modifier.fillMaxWidth()) {
              Text(
                text = "${entry.shortNewSha} · ${entry.comment.ifBlank { "(no message)" }}",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${entry.authorName} · ${formatReflogTime(entry.timestampMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
              )
              if (entry.newSha == state.reflog.firstOrNull()?.newSha) {
                Text("Current HEAD", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
              } else {
                TextButton(
                  onClick = {
                    showReflogDialog = false
                    pendingRestoreReflog = entry
                  },
                  modifier = Modifier.testTag("reflog_restore_${entry.index}"),
                ) {
                  Text("Restore to this state")
                }
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { showReflogDialog = false }) { Text("Close") } },
    )
  }
}

private fun formatReflogTime(timestampMillis: Long): String =
  if (timestampMillis <= 0L) "unknown time"
  else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestampMillis))

@Composable
fun BranchesAndConflictsPanel(
  state: RepositoriesUiState,
  viewModel: RepositoriesViewModel,
) {
  val ext = GitFlowPalette.colors
  var showCreateBranch by remember { mutableStateOf(false) }
  var pendingDeleteBranch by remember { mutableStateOf<GitBranch?>(null) }
  var activeConflict by remember { mutableStateOf<MergeConflictFile?>(null) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (state.conflicts.isNotEmpty()) {
      item {
        Text(
          "Merge Conflicts (${state.conflicts.size})",
          style = MaterialTheme.typography.titleMedium,
          color = ext.removed,
        )
      }
      items(state.conflicts, key = { it.path }) { conflict ->
        GitFlowPanel(borderColor = ext.removed, modifier = Modifier.fillMaxWidth()) {
          Text(conflict.path, style = MaterialTheme.typography.labelMedium)
          Text(
            "${conflict.conflictCount} conflict block(s)",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { viewModel.resolveConflict(conflict.path, conflict.oursContent) }) {
              Text("Keep Ours")
            }
            OutlinedButton(onClick = { viewModel.resolveConflict(conflict.path, conflict.theirsContent) }) {
              Text("Take Theirs")
            }
            Button(onClick = { activeConflict = conflict }) { Text("Edit") }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Branches (${state.branches.size})", style = MaterialTheme.typography.titleMedium)
        Button(
          onClick = { showCreateBranch = true },
          modifier = Modifier.testTag("create_branch_btn"),
        ) {
          Text("New Branch")
        }
      }
    }

    itemsIndexed(state.branches, key = { idx, branch -> "branch_${idx}_${branch.fullName}" }) { _, branch ->
      GitFlowPanel(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (branch.isCurrent) ext.branch else ext.border,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            BranchBadge(branchName = branch.name, ahead = branch.ahead, behind = branch.behind)
            if (branch.isRemote) {
              Spacer(Modifier.height(3.dp))
              Text("Remote branch", style = MaterialTheme.typography.labelSmall, color = ext.textMuted)
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!branch.isCurrent) {
              OutlinedButton(onClick = { viewModel.checkoutBranch(branch.name) }) { Text("Checkout") }
            }
            if (state.advancedMode && !branch.isCurrent) {
              TextButton(onClick = { viewModel.mergeBranch(branch.name) }) { Text("Merge") }
              if (!branch.isRemote) {
                TextButton(onClick = { pendingDeleteBranch = branch }) {
                  Text("Delete", color = ext.removed)
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateBranch) {
    SingleInputDialog(
      title = "Create Branch",
      label = "Branch name (e.g. feature/login)",
      confirmLabel = "Create & Switch",
      onConfirm = {
        showCreateBranch = false
        viewModel.createBranch(it, checkout = true)
      },
      onDismiss = { showCreateBranch = false },
    )
  }

  pendingDeleteBranch?.let { b ->
    DestructiveConfirmDialog(
      title = "Delete branch '${b.name}'?",
      consequence = "Deletes local branch '${b.name}'. Unmerged commits on this branch may become unreachable.",
      confirmLabel = "Delete",
      onConfirm = {
        viewModel.deleteBranch(b.name, force = true)
        pendingDeleteBranch = null
      },
      onDismiss = { pendingDeleteBranch = null },
    )
  }

  activeConflict?.let { conflict ->
    var editorText by remember(conflict.path) { mutableStateOf(conflict.rawContent) }
    AlertDialog(
      onDismissRequest = { activeConflict = null },
      title = { Text("Resolve ${conflict.path}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editorText = conflict.oursContent }) { Text("Ours") }
            OutlinedButton(onClick = { editorText = conflict.theirsContent }) { Text("Theirs") }
            OutlinedButton(onClick = { editorText = conflict.oursContent + "\n" + conflict.theirsContent }) {
              Text("Both")
            }
          }
          OutlinedTextField(
            value = editorText,
            onValueChange = { editorText = it },
            textStyle = MaterialTheme.typography.labelSmall,
            modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 280.dp),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.resolveConflict(conflict.path, editorText)
            activeConflict = null
          }
        ) {
          Text("Mark Resolved")
        }
      },
      dismissButton = { TextButton(onClick = { activeConflict = null }) { Text("Cancel") } },
    )
  }
}

@Composable
fun RepoGitHubPanel(
  state: RepositoriesUiState,
  viewModel: RepositoriesViewModel,
) {
  val ext = GitFlowPalette.colors
  var showCreatePr by remember { mutableStateOf(false) }
  var showCreateIssue by remember { mutableStateOf(false) }

  LaunchedEffect(state.openRepo?.id, state.openRepo?.owner, state.openRepo?.remoteUrl) {
    if (!state.openRepo?.owner.isNullOrBlank()) {
      viewModel.loadGitHubRepoFeatures()
    }
  }

  if (state.openRepo?.owner.isNullOrBlank()) {
    GitFlowPanel(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
      Text("Local Repository", style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(4.dp))
      Text(
        "Add a GitHub 'origin' remote in the Config tab to browse Pull Requests, Issues, Releases, and GitHub Actions.",
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
      )
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = {
            viewModel.clearPrGenerationError()
            showCreatePr = true
          },
          modifier = Modifier.weight(1f),
        ) {
          Text("New PR")
        }
        OutlinedButton(onClick = { showCreateIssue = true }, modifier = Modifier.weight(1f)) {
          Text("New Issue")
        }
        OutlinedButton(onClick = { viewModel.loadGitHubRepoFeatures() }) {
          Text("Sync")
        }
      }
    }

    item { Text("Pull Requests (${state.pullRequests.size})", style = MaterialTheme.typography.titleMedium) }
    items(state.pullRequests, key = { "pr_${it.id}" }) { pr ->
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("#${pr.number} ${pr.title}", style = MaterialTheme.typography.titleMedium)
        Text(
          "${pr.headBranch} -> ${pr.baseBranch} · ${pr.state} by @${pr.authorLogin}",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
    }

    item { Text("Issues (${state.issues.size})", style = MaterialTheme.typography.titleMedium) }
    items(state.issues, key = { "issue_${it.id}" }) { issue ->
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("#${issue.number} ${issue.title}", style = MaterialTheme.typography.titleMedium)
        Text(
          "${issue.state} · @${issue.authorLogin} · ${issue.commentsCount} comment(s)",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
    }

    item { Text("GitHub Actions (${state.workflowRuns.size})", style = MaterialTheme.typography.titleMedium) }
    items(state.workflowRuns, key = { "run_${it.id}" }) { run ->
      GitFlowPanel(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.loadWorkflowLog(run.id) }) {
        Text(run.name, style = MaterialTheme.typography.titleMedium)
        Text(
          "${run.branch} · ${run.status} / ${run.conclusion ?: "in progress"} (tap for logs)",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
    }

    item { Text("Releases (${state.releases.size})", style = MaterialTheme.typography.titleMedium) }
    items(state.releases, key = { "rel_${it.id}" }) { rel ->
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("${rel.name} (${rel.tagName})", style = MaterialTheme.typography.titleMedium)
        if (rel.body.isNotBlank()) {
          Text(rel.body, style = MaterialTheme.typography.bodyMedium, color = ext.textMuted, maxLines = 2)
        }
      }
    }

    if (state.contributors.isNotEmpty()) {
      item { Text("Contributors (${state.contributors.size})", style = MaterialTheme.typography.titleMedium) }
      items(state.contributors, key = { "contrib_${it.login}" }) { c ->
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("@${c.login} · ${c.contributions} commits", style = MaterialTheme.typography.bodyMedium)
        }
      }
    }
  }

  state.selectedWorkflowLog?.let { logText ->
    AlertDialog(
      onDismissRequest = { viewModel.closeWorkflowLog() },
      title = { Text("Workflow Logs") },
      text = {
        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
          item { Text(logText, style = MaterialTheme.typography.labelSmall) }
        }
      },
      confirmButton = { TextButton(onClick = { viewModel.closeWorkflowLog() }) { Text("Close") } },
    )
  }

  if (showCreatePr) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var head by remember { mutableStateOf(state.openRepo?.currentBranch ?: "main") }
    var base by remember { mutableStateOf(state.openRepo?.defaultBranch ?: "main") }
    AlertDialog(
      onDismissRequest = {
        showCreatePr = false
        viewModel.consumeGeneratedPr()
        viewModel.clearPrGenerationError()
      },
      title = { Text("Create Pull Request") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = { viewModel.generatePrDescription(head, base) },
            enabled = !state.isGeneratingPr,
            modifier = Modifier.fillMaxWidth().testTag("generate_pr_description_btn"),
          ) {
            if (state.isGeneratingPr) {
              Text("Generating PR title & description...")
            } else {
              Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Generate with AI")
            }
          }
          state.prGenerationError?.let { err ->
            Text(err, style = MaterialTheme.typography.labelSmall, color = ext.removed)
          }
          LaunchedEffect(state.generatedPrTitle, state.generatedPrBody) {
            val generatedTitle = state.generatedPrTitle
            val generatedBody = state.generatedPrBody
            if (generatedTitle != null || generatedBody != null) {
              if (generatedTitle != null) title = generatedTitle
              if (generatedBody != null) body = generatedBody
              viewModel.consumeGeneratedPr()
            }
          }
          OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
          OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Description") })
          OutlinedTextField(value = head, onValueChange = { head = it }, label = { Text("Head branch") })
          OutlinedTextField(value = base, onValueChange = { base = it }, label = { Text("Base branch") })
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showCreatePr = false
            viewModel.createPullRequest(title, body, head, base)
          },
          enabled = title.isNotBlank(),
        ) { Text("Create PR") }
      },
      dismissButton = {
        TextButton(
          onClick = {
            showCreatePr = false
            viewModel.consumeGeneratedPr()
            viewModel.clearPrGenerationError()
          }
        ) { Text("Cancel") }
      },
    )
  }

  if (showCreateIssue) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showCreateIssue = false },
      title = { Text("Create Issue") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
          OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Details") })
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showCreateIssue = false
            viewModel.createIssue(title, body)
          },
          enabled = title.isNotBlank(),
        ) { Text("Submit Issue") }
      },
      dismissButton = { TextButton(onClick = { showCreateIssue = false }) { Text("Cancel") } },
    )
  }
}

@Composable
fun RepoSettingsPanel(
  state: RepositoriesUiState,
  viewModel: RepositoriesViewModel,
) {
  val ext = GitFlowPalette.colors
  var remoteName by remember { mutableStateOf("origin") }
  var remoteUrl by remember { mutableStateOf("") }
  var tagName by remember { mutableStateOf("") }
  var authorName by remember(state.openRepo?.id, state.gitConfig) {
    mutableStateOf(state.gitConfig["user.name"].orEmpty())
  }
  var authorEmail by remember(state.openRepo?.id, state.gitConfig) {
    mutableStateOf(state.gitConfig["user.email"].orEmpty())
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Remotes (${state.remotes.size})", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        if (state.remotes.isEmpty()) {
          Text(
            "No remotes configured yet. Add an 'origin' GitHub HTTPS URL below to enable push, pull, and GitHub integration.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
        } else {
          state.remotes.forEach { remote ->
            Row(
              modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(remote.name, style = MaterialTheme.typography.labelLarge)
                Text(remote.fetchUrl, style = MaterialTheme.typography.labelSmall, color = ext.textMuted)
              }
              TextButton(
                onClick = {
                  remoteName = remote.name
                  remoteUrl = remote.fetchUrl
                }
              ) {
                Text("Edit")
              }
              TextButton(onClick = { viewModel.removeRemote(remote.name) }) {
                Text("Remove", color = ext.removed)
              }
            }
          }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
          value = remoteName,
          onValueChange = { remoteName = it },
          label = { Text("Remote name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
          value = remoteUrl,
          onValueChange = { remoteUrl = it },
          label = { Text("Remote HTTPS URL") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(
          onClick = {
            viewModel.addRemote(remoteName, remoteUrl)
            remoteUrl = ""
          },
          enabled = remoteName.isNotBlank() && remoteUrl.isNotBlank(),
        ) {
          Text("Save Remote")
        }
      }
    }

    item {
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Tags (${state.tags.size})", style = MaterialTheme.typography.titleMedium)
        state.tags.forEach { tag ->
          Text("${tag.name} -> ${tag.targetSha.take(7)}", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(
            value = tagName,
            onValueChange = { tagName = it },
            label = { Text("New tag (e.g. v1.0.0)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = {
              viewModel.createTag(tagName, null)
              tagName = ""
            },
            enabled = tagName.isNotBlank(),
          ) {
            Text("Tag")
          }
        }
      }
    }

    if (state.advancedMode) {
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("Repository Git Config", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(6.dp))
          OutlinedTextField(
            value = authorName,
            onValueChange = { authorName = it },
            label = { Text("user.name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(6.dp))
          OutlinedTextField(
            value = authorEmail,
            onValueChange = { authorEmail = it },
            label = { Text("user.email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(8.dp))
          Button(
            onClick = {
              if (authorName.isNotBlank()) viewModel.updateGitConfig("user", "name", authorName)
              if (authorEmail.isNotBlank()) viewModel.updateGitConfig("user", "email", authorEmail)
            }
          ) {
            Text("Save Git Config")
          }
        }
      }
    }
  }
}
