package com.example.feature.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.providers.AIModel
import com.example.core.designsystem.GitFlowPalette
import com.example.core.designsystem.GitFlowPanel

internal fun filterAIModels(models: List<AIModel>, query: String): List<AIModel> {
  val tokens =
    query
      .trim()
      .lowercase()
      .split(Regex("\\s+"))
      .filter { it.isNotEmpty() }
  if (tokens.isEmpty()) return models
  return models.filter { model ->
    val haystack = "${model.id} ${model.displayName}".lowercase()
    tokens.all { token -> haystack.contains(token) }
  }
}

@Composable
fun ModelPickerDialog(
  providerName: String,
  selectedModelId: String,
  models: List<AIModel>,
  isLoading: Boolean,
  errorMessage: String?,
  onRefresh: () -> Unit,
  onSelectModel: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val ext = GitFlowPalette.colors
  var searchQuery by remember { mutableStateOf("") }
  val filtered = remember(models, searchQuery) { filterAIModels(models, searchQuery) }
  val trimmedQuery = searchQuery.trim()
  val hasExactMatch = filtered.any { it.id.equals(trimmedQuery, ignoreCase = true) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Select Model", style = MaterialTheme.typography.titleMedium)
          Text(
            text = providerName,
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = onRefresh,
          enabled = !isLoading,
          modifier = Modifier.testTag("model_picker_refresh_btn"),
        ) {
          Icon(
            Icons.Filled.Refresh,
            contentDescription = "Refresh models",
            tint = MaterialTheme.colorScheme.primary,
          )
        }
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().testTag("model_picker_dialog"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          placeholder = { Text("Search models...") },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = {
            if (searchQuery.isNotEmpty()) {
              IconButton(onClick = { searchQuery = "" }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("model_picker_search"),
        )

        if (isLoading) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            text = "Fetching available models from provider...",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
        }

        errorMessage?.let { err ->
          GitFlowPanel(borderColor = ext.removed, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(err, style = MaterialTheme.typography.labelSmall, color = ext.removed)
              OutlinedButton(onClick = onRefresh) {
                Text("Retry Fetch")
              }
            }
          }
        }

        if (models.isNotEmpty()) {
          Text(
            text =
              if (trimmedQuery.isEmpty()) "${models.size} model${if (models.size == 1) "" else "s"} available"
              else "Showing ${filtered.size} of ${models.size} models",
            style = MaterialTheme.typography.labelSmall,
            color = ext.textMuted,
          )
        }

        LazyColumn(
          modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 340.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (!isLoading && filtered.isEmpty()) {
            item {
              GitFlowPanel(modifier = Modifier.fillMaxWidth()) {
                Text(
                  text =
                    if (models.isEmpty()) "No models loaded yet. Tap refresh or type a custom model ID above."
                    else "No models match \"$trimmedQuery\".",
                  style = MaterialTheme.typography.bodySmall,
                  color = ext.textMuted,
                )
              }
            }
          } else {
            items(filtered, key = { it.id }) { model ->
              val isSelected = model.id == selectedModelId
              GitFlowPanel(
                elevated = isSelected,
                borderColor = if (isSelected) MaterialTheme.colorScheme.primary else ext.border,
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable {
                      onSelectModel(model.id)
                      onDismiss()
                    }
                    .testTag("model_item_${model.id}"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = model.displayName,
                      style = MaterialTheme.typography.labelLarge,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (model.displayName != model.id) {
                      Spacer(Modifier.height(2.dp))
                      Text(
                        text = model.id,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }
                  if (isSelected) {
                    Icon(
                      Icons.Filled.Check,
                      contentDescription = "Selected model",
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(18.dp).padding(start = 4.dp),
                    )
                  }
                }
              }
            }
          }
        }

        if (trimmedQuery.isNotEmpty() && !hasExactMatch) {
          Button(
            onClick = {
              onSelectModel(trimmedQuery)
              onDismiss()
            },
            modifier = Modifier.fillMaxWidth().testTag("model_use_custom_btn"),
          ) {
            Text("Use \"$trimmedQuery\"", maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    },
  )
}
