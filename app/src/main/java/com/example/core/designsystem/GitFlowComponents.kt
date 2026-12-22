package com.example.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.GitFlowError
import com.example.domain.models.DiffHunk
import com.example.domain.models.DiffLineType
import com.example.domain.models.FileChangeType
import com.example.domain.models.FileDiff

@Composable
fun GitFlowPanel(
  modifier: Modifier = Modifier,
  elevated: Boolean = false,
  onClick: (() -> Unit)? = null,
  borderColor: Color = GitFlowPalette.colors.border,
  content: @Composable ColumnScope.() -> Unit,
) {
  val bg =
    if (elevated) GitFlowPalette.colors.surfaceElevated else GitFlowPalette.colors.surfaceSubtle
  val shape = RoundedCornerShape(8.dp)
  val baseMod =
    modifier
      .clip(shape)
      .background(bg)
      .border(1.dp, borderColor, shape)
      .let { if (onClick != null) it.clickable(onClick = onClick) else it }
      .padding(14.dp)
  Column(modifier = baseMod, content = content)
}

@Composable
fun BranchBadge(
  branchName: String,
  ahead: Int = 0,
  behind: Int = 0,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
) {
  val ext = GitFlowPalette.colors
  Surface(
    modifier =
      modifier.let { if (onClick != null) it.clickable(onClick = onClick) else it },
    shape = RoundedCornerShape(6.dp),
    color = ext.branchBg,
    border = BorderStroke(1.dp, ext.branch.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = Icons.Filled.AccountTree,
        contentDescription = "Branch",
        tint = ext.branch,
        modifier = Modifier.size(13.dp),
      )
      Text(
        text = branchName,
        style = MaterialTheme.typography.labelMedium,
        color = ext.branch,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (ahead > 0 || behind > 0) {
        Text(
          text = buildString {
            if (ahead > 0) append("↑$ahead")
            if (ahead > 0 && behind > 0) append(" ")
            if (behind > 0) append("↓$behind")
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}

@Composable
fun CommitHashPill(sha: String, modifier: Modifier = Modifier) {
  val ext = GitFlowPalette.colors
  Box(
    modifier =
      modifier
        .clip(RoundedCornerShape(4.dp))
        .background(ext.surfaceElevated)
        .border(1.dp, ext.border, RoundedCornerShape(4.dp))
        .padding(horizontal = 6.dp, vertical = 2.dp)
  ) {
    Text(
      text = sha.take(7),
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.primary,
    )
  }
}

@Composable
fun ChangeStatusBadge(type: FileChangeType, isStaged: Boolean = false) {
  val ext = GitFlowPalette.colors
  val (label, color, bg) =
    when {
      type == FileChangeType.CONFLICTING -> Triple("CONFLICT", ext.removed, ext.removedBg)
      type == FileChangeType.ADDED -> Triple(if (isStaged) "STAGED +" else "ADDED", ext.added, ext.addedBg)
      type == FileChangeType.DELETED -> Triple(if (isStaged) "STAGED -" else "DELETED", ext.removed, ext.removedBg)
      type == FileChangeType.UNTRACKED -> Triple("NEW", ext.added, ext.addedBg)
      type == FileChangeType.RENAMED -> Triple("RENAMED", ext.branch, ext.branchBg)
      isStaged -> Triple("STAGED", ext.added, ext.addedBg)
      else -> Triple("MODIFIED", ext.modified, ext.modifiedBg)
    }

  Box(
    modifier =
      Modifier.clip(RoundedCornerShape(4.dp))
        .background(bg)
        .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
        .padding(horizontal = 6.dp, vertical = 2.dp)
  ) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
  }
}

@Composable
fun GitFlowErrorCard(
  error: GitFlowError,
  onDismiss: () -> Unit,
  onRecoveryAction: ((GitFlowError.RecoveryAction) -> Unit)? = null,
) {
  val ext = GitFlowPalette.colors
  GitFlowPanel(
    borderColor = ext.removed.copy(alpha = 0.65f),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.ErrorOutline,
        contentDescription = "Error",
        tint = ext.removed,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(8.dp))
      Text(
        text = error.title,
        style = MaterialTheme.typography.titleMedium,
        color = ext.removed,
        modifier = Modifier.weight(1f),
      )
      TextButton(onClick = onDismiss) { Text("Dismiss") }
    }
    Spacer(Modifier.height(4.dp))
    Text(
      text = error.message,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
    if (!error.recoveryHint.isNullOrBlank()) {
      Spacer(Modifier.height(6.dp))
      Text(
        text = error.recoveryHint,
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
      )
    }
    val action = error.recoveryAction
    if (action != null && onRecoveryAction != null) {
      Spacer(Modifier.height(10.dp))
      val label =
        when (action) {
          GitFlowError.RecoveryAction.PULL_AND_RETRY -> "Pull Remote Changes"
          GitFlowError.RecoveryAction.REAUTHENTICATE_GITHUB -> "Open GitHub Accounts"
          GitFlowError.RecoveryAction.RESOLVE_CONFLICTS -> "Open Conflict Resolver"
          GitFlowError.RecoveryAction.CONFIGURE_AUTHOR -> "Configure Author"
          GitFlowError.RecoveryAction.RETRY -> "Retry"
        }
      OutlinedButton(onClick = { onRecoveryAction(action) }) { Text(label) }
    }
  }
}

@Composable
fun DiffFileCard(
  fileDiff: FileDiff,
  advancedMode: Boolean,
  onStageHunk: ((DiffHunk) -> Unit)? = null,
) {
  val ext = GitFlowPalette.colors
  var expanded by remember(fileDiff.filePath, fileDiff.isStaged) {
    mutableStateOf(false)
  }
  val maxLinesToRender = if (expanded) 220 else 60
  val totalLineCount =
    remember(fileDiff) {
      fileDiff.hunks.sumOf { h -> h.lines.count { it.type != DiffLineType.HEADER } }
    }

  GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = fileDiff.filePath,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.width(8.dp))
      ChangeStatusBadge(fileDiff.changeType, fileDiff.isStaged)
    }

    if (fileDiff.isBinary) {
      Spacer(Modifier.height(8.dp))
      Text(
        text = "Binary or large file changed (preview omitted).",
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
      )
      return@GitFlowPanel
    }

    if (fileDiff.hunks.isEmpty()) {
      Spacer(Modifier.height(8.dp))
      Text(
        text = "No textual line changes.",
        style = MaterialTheme.typography.bodyMedium,
        color = ext.textMuted,
      )
      return@GitFlowPanel
    }

    Spacer(Modifier.height(8.dp))
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(6.dp))
          .border(1.dp, ext.border, RoundedCornerShape(6.dp))
          .horizontalScroll(rememberScrollState()),
    ) {
      var renderedLines = 0
      for (hunk in fileDiff.hunks) {
        if (renderedLines >= maxLinesToRender) break
        Row(
          modifier =
            Modifier.background(ext.diffHunkBg)
              .padding(horizontal = 8.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = hunk.header,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
          )
          if (advancedMode && !fileDiff.isStaged && onStageHunk != null) {
            Spacer(Modifier.width(12.dp))
            Text(
              text = "[Stage Hunk]",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = ext.added,
              modifier = Modifier.clickable { onStageHunk(hunk) }.padding(horizontal = 4.dp),
            )
          }
        }
        for (line in hunk.lines) {
          if (line.type == DiffLineType.HEADER) continue
          if (renderedLines >= maxLinesToRender) break
          renderedLines++
          val (rowBg, prefix, textColor) =
            when (line.type) {
              DiffLineType.ADDED -> Triple(ext.addedBg, "+", ext.added)
              DiffLineType.REMOVED -> Triple(ext.removedBg, "-", ext.removed)
              DiffLineType.CONTEXT -> Triple(Color.Transparent, " ", MaterialTheme.colorScheme.onSurface)
              DiffLineType.HEADER -> Triple(ext.diffHunkBg, "@", MaterialTheme.colorScheme.primary)
            }
          val safeText =
            if (line.content.length > 400) line.content.take(400) + "…" else line.content
          Row(
            modifier = Modifier.background(rowBg).padding(horizontal = 6.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val oldNum = line.oldLineNumber?.toString()?.padStart(3) ?: "   "
            val newNum = line.newLineNumber?.toString()?.padStart(3) ?: "   "
            Text(
              text = "$oldNum $newNum $prefix ",
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
              color = ext.textMuted,
              maxLines = 1,
            )
            Text(
              text = safeText,
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
              color = textColor,
              maxLines = 1,
            )
          }
        }
      }
    }

    if (totalLineCount > maxLinesToRender) {
      Spacer(Modifier.height(6.dp))
      if (!expanded) {
        TextButton(onClick = { expanded = true }) {
          Text("Show more diff lines (${totalLineCount - maxLinesToRender} remaining)")
        }
      } else {
        Text(
          text = "Showing first $maxLinesToRender of $totalLineCount lines.",
          style = MaterialTheme.typography.labelSmall,
          color = ext.textMuted,
        )
      }
    }
  }
}

@Composable
fun CommitGraphRail(
  laneIndex: Int,
  hasParent: Boolean,
  isMergeCommit: Boolean,
  modifier: Modifier = Modifier,
) {
  val primary = MaterialTheme.colorScheme.primary
  val branchColor = GitFlowPalette.colors.branch
  val nodeColor = if (isMergeCommit) branchColor else primary
  Canvas(modifier = modifier.width(28.dp).height(52.dp)) {
    val x = (size.width * 0.5f) + (laneIndex.coerceIn(0, 2) * 5.dp.toPx())
    val cy = size.height * 0.42f
    drawLine(
      color = nodeColor.copy(alpha = 0.45f),
      start = Offset(x, 0f),
      end = Offset(x, cy),
      strokeWidth = 2.dp.toPx(),
      cap = StrokeCap.Round,
    )
    if (hasParent) {
      drawLine(
        color = nodeColor.copy(alpha = 0.45f),
        start = Offset(x, cy),
        end = Offset(x, size.height),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round,
      )
    }
    if (isMergeCommit) {
      drawLine(
        color = branchColor.copy(alpha = 0.5f),
        start = Offset(x + 7.dp.toPx(), size.height),
        end = Offset(x, cy),
        strokeWidth = 1.8.dp.toPx(),
      )
    }
    drawCircle(color = nodeColor, radius = 5.dp.toPx(), center = Offset(x, cy))
    drawCircle(color = Color(0xFF0B0F14), radius = 2.dp.toPx(), center = Offset(x, cy))
  }
}

/**
 * Selectable option row used when importing a folder through SAF to choose whether the selected
 * folder itself is kept or only its contents are imported.
 */
@Composable
fun ImportRootFolderOption(
  title: String,
  subtitle: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val ext = GitFlowPalette.colors
  val shape = RoundedCornerShape(8.dp)
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(shape)
        .background(
          if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else ext.surfaceSubtle
        )
        .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else ext.border, shape)
        .clickable(onClick = onClick)
        .padding(horizontal = 4.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(selected = selected, onClick = onClick)
    Spacer(Modifier.width(4.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(text = title, style = MaterialTheme.typography.labelLarge)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.labelSmall,
        color = ext.textMuted,
      )
    }
  }
}

@Composable
fun DestructiveConfirmDialog(
  title: String,
  consequence: String,
  confirmLabel: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Filled.WarningAmber,
        contentDescription = "Warning",
        tint = ext.removed,
      )
    },
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = {
      Text(
        text = consequence,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirm,
        colors = ButtonDefaults.buttonColors(containerColor = ext.removed),
      ) {
        Text(confirmLabel, color = Color.White)
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
