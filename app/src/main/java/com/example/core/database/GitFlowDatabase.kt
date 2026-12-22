package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
  entities =
    [
      RepositoryEntity::class,
      GitAccountEntity::class,
      AIProviderEntity::class,
      AIConversationEntity::class,
      AIMessageEntity::class,
    ],
  version = 1,
  exportSchema = false,
)
abstract class GitFlowDatabase : RoomDatabase() {
  abstract fun repositoryDao(): RepositoryDao

  abstract fun gitAccountDao(): GitAccountDao

  abstract fun aiProviderDao(): AIProviderDao

  abstract fun aiConversationDao(): AIConversationDao

  companion object {
    fun create(context: Context): GitFlowDatabase =
      Room.databaseBuilder(context.applicationContext, GitFlowDatabase::class.java, "gitflow.db")
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()
  }
}
