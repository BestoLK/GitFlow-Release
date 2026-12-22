package com.example.feature.home

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.common.AppCredits
import com.example.core.designsystem.BranchBadge
import com.example.core.designsystem.CommitHashPill
import com.example.core.designsystem.GitFlowErrorCard
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel
import com.example.domain.models.Repository
import com.example.domain.models.SyncState
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(
  viewModel: HomeViewModel,
  onOpenRepository: (String) -> Unit,
  onNavigateToRepositories: () -> Unit,
  onNavigateToChanges: () -> Unit,
  onNavigateToSettings: () -> Unit,
  onQuickCreateRepo: () -> Unit,
  onQuickCloneRepo: () -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val ext = GitFlowPalette.colors

  LazyColumn(
    modifier = Modifier.fillMaxSize().background(ext.canvas).testTag("home_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      // Hero Banner with custom GitFlow branch network artwork
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ext.surfaceSubtle),
      ) {
        Image(
          painter = painterResource(id = R.drawable.img_gitflow_hero_1797178559090),
          contentDescription = "GitFlow Workspace Banner",
          modifier = Modifier.fillMaxSize(),
          contentScale = ContentScale.Crop,
        )
        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(
                Brush.horizontalGradient(
                  listOf(
                    ext.canvas.copy(alpha = 0.94f),
                    ext.canvas.copy(alpha = 0.72f),
                    Color.Transparent,
                  )
                )
              )
              .padding(16.dp),
        ) {
          Column(modifier = Modifier.align(Alignment.CenterStart)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = "GitFlow",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Spacer(Modifier.width(10.dp))
              IconButton(
                onClick = { viewModel.refresh() },
                modifier = Modifier.size(32.dp).testTag("home_refresh_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Refresh,
                  contentDescription = "Refresh status",
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
            }
            Text(
              text = "Local-first Git engine & GitHub client",
              style = MaterialTheme.typography.bodyMedium,
              color = ext.textMuted,
            )
            Spacer(Modifier.height(10.dp))
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              val connected = state.activeAccount != null
              Row(
                modifier =
                  Modifier.clip(RoundedCornerShape(6.dp))
                    .background(if (connected) ext.addedBg else ext.surfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector =
                    if (connected) Icons.Outlined.VerifiedUser else Icons.Outlined.CloudOff,
                  contentDescription = "GitHub connection status",
                  tint = if (connected) ext.added else ext.textMuted,
                  modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                  text =
                    state.activeAccount?.let { "@${it.username}" } ?: "GitHub Disconnected",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (connected) ext.added else ext.textMuted,
                )
              }
            }
          }
        }
      }
    }

    state.error?.let { err ->
      item {
        GitFlowErrorCard(error = err, onDismiss = { viewModel.dismissError() })
      }
    }

    // Metrics Strip
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        MetricBox(
          label = "Repositories",
          value = state.repositories.size.toString(),
          accent = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
          onClick = onNavigateToRepositories,
        )
        MetricBox(
          label = "Pending Changes",
          value = state.totalPendingChanges.toString(),
          accent = if (state.totalPendingChanges > 0) ext.modified else ext.added,
          modifier = Modifier.weight(1f),
          onClick = onNavigateToChanges,
        )
        MetricBox(
          label = "Active Branch",
          value = state.activeRepository?.currentBranch ?: "—",
          accent = ext.branch,
          modifier = Modifier.weight(1f),
          onClick = { state.activeRepository?.let { onOpenRepository(it.id) } },
        )
      }
    }

    // Quick Actions
    item {
      GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          QuickActionChip(
            icon = Icons.Filled.Add,
            label = "New Repo",
            modifier = Modifier.weight(1f).testTag("quick_new_repo"),
            onClick = onQuickCreateRepo,
          )
          QuickActionChip(
            icon = Icons.Filled.CloudDownload,
            label = "Clone",
            modifier = Modifier.weight(1f).testTag("quick_clone_repo"),
            onClick = onQuickCloneRepo,
          )
        }
        Spacer(Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          QuickActionChip(
            icon = Icons.Filled.UploadFile,
            label = "Stage & Commit",
            modifier = Modifier.weight(1f).testTag("quick_changes"),
            onClick = onNavigateToChanges,
          )
          QuickActionChip(
            icon = Icons.Filled.FolderOpen,
            label = if (state.activeAccount == null) "Connect GitHub" else "All Repos",
            modifier = Modifier.weight(1f).testTag("quick_account"),
            onClick =
              if (state.activeAccount == null) onNavigateToSettings else onNavigateToRepositories,
          )
        }
      }
    }

    // Recently Accessed Repositories
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Recent Repositories", style = MaterialTheme.typography.titleMedium)
        if (state.repositories.isNotEmpty()) {
          Text(
            text = "${state.repositories.size} on device",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
        }
      }
    }

    if (state.repositories.isEmpty()) {
      item {
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Text("No local repositories yet", style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(4.dp))
          Text(
            text =
              "Create a new local Git repository, clone from GitHub, or import an existing folder on your device.",
            style = MaterialTheme.typography.bodyMedium,
            color = ext.textMuted,
          )
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onQuickCreateRepo, modifier = Modifier.testTag("empty_create_repo")) {
              Text("Create Repository")
            }
            OutlinedButton(
              onClick = onQuickCloneRepo,
              modifier = Modifier.testTag("empty_clone_repo"),
            ) {
              Text("Clone URL")
            }
          }
        }
      }
    } else {
      items(state.repositories.take(5), key = { it.id }) { repo ->
        RecentRepoRow(
          repo = repo,
          isActive = repo.id == state.activeRepository?.id,
          onClick = {
            viewModel.selectRepository(repo.id)
            onOpenRepository(repo.id)
          },
        )
      }
    }

    // Recent Commits in Active Repository
    if (state.recentCommits.isNotEmpty()) {
      item {
        Spacer(Modifier.height(2.dp))
        Text(
          text = "Recent Commits · ${state.activeRepository?.name.orEmpty()}",
          style = MaterialTheme.typography.titleMedium,
        )
      }
      itemsIndexed(state.recentCommits, key = { idx, commit -> "home_commit_${idx}_${commit.sha}" }) { _, commit ->
        GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CommitHashPill(commit.shortSha)
            Spacer(Modifier.width(8.dp))
            Text(
              text = commit.message,
              style = MaterialTheme.typography.bodyMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
          }
          Spacer(Modifier.height(4.dp))
          Text(
            text =
              "${commit.authorName} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(commit.timestampMillis))}",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
        }
      }
    }

    // Developer credits footer
    item {
      val uriHandler = LocalUriHandler.current
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          text = "Made by ${AppCredits.DEVELOPER}",
          style = MaterialTheme.typography.labelMedium,
          color = ext.textMuted,
        )
        Text(
          text = AppCredits.COMPANY,
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = "Telegram channel: ${AppCredits.TELEGRAM_LABEL}",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
          modifier =
            Modifier.clickable { uriHandler.openUri(AppCredits.TELEGRAM_URL) }
              .testTag("home_credits_telegram"),
        )
      }
    }
  }
}

@Composable
private fun MetricBox(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(modifier = modifier, onClick = onClick) {
    Text(
      text = value,
      style = MaterialTheme.typography.headlineMedium,
      color = accent,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(2.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = ext.textMuted,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun QuickActionChip(
  icon: ImageVector,
  label: String,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  GitFlowPanel(modifier = modifier, elevated = true, onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(8.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun RecentRepoRow(
  repo: Repository,
  isActive: Boolean,
  onClick: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(
    modifier = Modifier.fillMaxWidth().testTag("recent_repo_${repo.name}"),
    borderColor = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else ext.border,
    onClick = onClick,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        val dotColor =
          when (repo.syncState) {
            SyncState.CONFLICT -> ext.removed
            SyncState.LOCAL_CHANGES -> ext.modified
            SyncState.AHEAD, SyncState.BEHIND, SyncState.DIVERGED -> MaterialTheme.colorScheme.primary
            else -> ext.added
          }
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(8.dp))
        Text(
          text = repo.owner?.let { "$it/${repo.name}" } ?: repo.name,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(Modifier.width(8.dp))
      BranchBadge(branchName = repo.currentBranch, ahead = repo.aheadCount, behind = repo.behindCount)
    }
    if (repo.pendingChangesCount > 0 || repo.description.isNotBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(
        text =
          if (repo.pendingChangesCount > 0) "${repo.pendingChangesCount} uncommitted change(s)"
          else repo.description,
        style = MaterialTheme.typography.bodyMedium,
        color = if (repo.pendingChangesCount > 0) ext.modified else ext.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
