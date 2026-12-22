package com.example.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "repositories")
data class RepositoryEntity(
  @PrimaryKey val id: String,
  val name: String,
  val localPath: String,
  val remoteUrl: String?,
  val owner: String?,
  val defaultBranch: String,
  val currentBranch: String,
  val lastOpenedAt: Long,
  val lastSyncedAt: Long?,
  val isPrivate: Boolean,
  val description: String,
)

@Entity(tableName = "git_accounts")
data class GitAccountEntity(
  @PrimaryKey val id: String,
  val username: String,
  val displayName: String,
  val email: String,
  val avatarUrl: String?,
  val host: String,
  val authType: String,
  val isActive: Boolean,
  val createdAt: Long,
)

@Entity(tableName = "ai_providers")
data class AIProviderEntity(
  @PrimaryKey val id: String,
  val name: String,
  val providerType: String,
  val baseUrl: String,
  val modelId: String,
  val temperature: Float,
  val maxContextFiles: Int,
  val streamingEnabled: Boolean,
  val toolCallingEnabled: Boolean,
  val permissionLevel: String,
  val isActive: Boolean,
)

@Entity(tableName = "ai_conversations")
data class AIConversationEntity(
  @PrimaryKey val id: String,
  val repositoryId: String,
  val title: String,
  val createdAt: Long,
  val updatedAt: Long,
)

@Entity(tableName = "ai_messages")
data class AIMessageEntity(
  @PrimaryKey val id: String,
  val conversationId: String,
  val role: String,
  val content: String,
  val timestampMillis: Long,
  val toolCallsJson: String,
)
