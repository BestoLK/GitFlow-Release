package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RepositoryDao {
  @Query("SELECT * FROM repositories ORDER BY lastOpenedAt DESC")
  fun observeAll(): Flow<List<RepositoryEntity>>

  @Query("SELECT * FROM repositories WHERE id = :id")
  suspend fun getById(id: String): RepositoryEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: RepositoryEntity)

  @Query("DELETE FROM repositories WHERE id = :id")
  suspend fun deleteById(id: String)

  @Query("UPDATE repositories SET lastOpenedAt = :openedAt WHERE id = :id")
  suspend fun updateLastOpened(id: String, openedAt: Long)
}

@Dao
interface GitAccountDao {
  @Query("SELECT * FROM git_accounts ORDER BY isActive DESC, createdAt DESC")
  fun observeAll(): Flow<List<GitAccountEntity>>

  @Query("SELECT * FROM git_accounts WHERE isActive = 1 LIMIT 1")
  suspend fun getActive(): GitAccountEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: GitAccountEntity)

  @Query("UPDATE git_accounts SET isActive = CASE WHEN id = :id THEN 1 ELSE 0 END")
  suspend fun setActive(id: String)

  @Query("DELETE FROM git_accounts WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface AIProviderDao {
  @Query("SELECT * FROM ai_providers ORDER BY isActive DESC, name ASC")
  fun observeAll(): Flow<List<AIProviderEntity>>

  @Query("SELECT * FROM ai_providers WHERE isActive = 1 LIMIT 1")
  suspend fun getActive(): AIProviderEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: AIProviderEntity)

  @Query("UPDATE ai_providers SET isActive = CASE WHEN id = :id THEN 1 ELSE 0 END")
  suspend fun setActive(id: String)

  @Query("DELETE FROM ai_providers WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface AIConversationDao {
  @Query("SELECT * FROM ai_conversations WHERE repositoryId = :repoId ORDER BY updatedAt DESC")
  fun observeConversations(repoId: String): Flow<List<AIConversationEntity>>

  @Query("SELECT * FROM ai_conversations WHERE id = :id LIMIT 1")
  suspend fun getConversation(id: String): AIConversationEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertConversation(entity: AIConversationEntity)

  @Query("UPDATE ai_conversations SET updatedAt = :updatedAt WHERE id = :id")
  suspend fun touchConversation(id: String, updatedAt: Long)

  @Query("UPDATE ai_conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
  suspend fun updateConversationTitle(id: String, title: String, updatedAt: Long)

  @Query("SELECT * FROM ai_messages WHERE conversationId = :conversationId ORDER BY timestampMillis ASC")
  fun observeMessages(conversationId: String): Flow<List<AIMessageEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertMessage(entity: AIMessageEntity)

  @Query("DELETE FROM ai_messages WHERE conversationId = :conversationId")
  suspend fun deleteMessagesByConversation(conversationId: String)

  @Query("DELETE FROM ai_conversations WHERE id = :id")
  suspend fun deleteConversationById(id: String)

  @Query("DELETE FROM ai_messages WHERE conversationId IN (SELECT id FROM ai_conversations WHERE repositoryId = :repoId)")
  suspend fun deleteMessagesByRepository(repoId: String)

  @Query("DELETE FROM ai_conversations WHERE repositoryId = :repoId")
  suspend fun deleteConversationsByRepository(repoId: String)

  @Transaction
  suspend fun deleteConversationAndMessages(conversationId: String) {
    deleteMessagesByConversation(conversationId)
    deleteConversationById(conversationId)
  }

  @Transaction
  suspend fun deleteAllForRepository(repoId: String) {
    deleteMessagesByRepository(repoId)
    deleteConversationsByRepository(repoId)
  }
}
