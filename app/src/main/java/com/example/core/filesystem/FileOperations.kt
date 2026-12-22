package com.example.core.filesystem

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.security.PathSafety
import com.example.domain.models.FileChangeType
import com.example.domain.models.GitFile
import com.example.domain.models.GitStatus
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.withContext

class FileOperations(private val dispatchers: AppDispatchers) {

  suspend fun listDirectory(
    repoRootPath: String,
    relativeDir: String = "",
    status: GitStatus? = null,
  ): AppResult<List<GitFile>> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val targetDir =
          if (relativeDir.isBlank()) repoRoot
          else PathSafety.resolveSafe(repoRoot, relativeDir)
        require(targetDir.exists() && targetDir.isDirectory) {
          "Directory does not exist: $relativeDir"
        }

        val statusMap = buildMap<String, FileChangeType> {
          status?.staged?.forEach { put(it.path, it.type) }
          status?.unstaged?.forEach { put(it.path, it.type) }
          status?.untracked?.forEach { put(it.path, FileChangeType.UNTRACKED) }
          status?.conflicting?.forEach { put(it.path, FileChangeType.CONFLICTING) }
        }

        val children = targetDir.listFiles()?.toList().orEmpty()
        children
          .filter { it.name != ".git" && PathSafety.isSafeWithinRepo(repoRoot, it) }
          .map { child ->
            val relPath =
              if (relativeDir.isBlank()) child.name
              else "${relativeDir.trimEnd('/')}/${child.name}"
            val isSymlink = Files.isSymbolicLink(child.toPath())
            val directStatus = statusMap[relPath]
            val folderHasChanges =
              if (child.isDirectory && directStatus == null) {
                val prefix = "$relPath/"
                statusMap.entries.firstOrNull { it.key.startsWith(prefix) }?.value
              } else {
                null
              }
            GitFile(
              name = child.name,
              relativePath = relPath,
              isDirectory = child.isDirectory,
              sizeBytes = if (child.isFile) child.length() else 0L,
              lastModifiedMillis = child.lastModified(),
              changeStatus = directStatus ?: folderHasChanges,
              isSymbolicLink = isSymlink,
            )
          }
          .sortedWith(compareBy<GitFile> { !it.isDirectory }.thenBy { it.name.lowercase() })
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Browse files")) },
      )
    }

  suspend fun listAllFilesRecursive(
    repoRootPath: String,
    relativeDir: String = "",
    maxResults: Int = 500,
  ): AppResult<List<String>> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val startDir =
          if (relativeDir.isBlank()) repoRoot
          else PathSafety.resolveSafe(repoRoot, relativeDir)
        val results = mutableListOf<String>()
        val rootCanonical = repoRoot.canonicalFile
        val queue = ArrayDeque<File>()
        queue.add(startDir)

        while (queue.isNotEmpty() && results.size < maxResults) {
          val dir = queue.removeFirst()
          val files = dir.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
          for (child in files) {
            if (child.name == ".git" || !PathSafety.isSafeWithinRepo(repoRoot, child)) continue
            if (child.isDirectory) {
              queue.add(child)
            } else {
              val rel = child.canonicalFile.relativeTo(rootCanonical).path.replace('\\', '/')
              results.add(rel)
              if (results.size >= maxResults) break
            }
          }
        }
        results
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "List files")) },
      )
    }

  suspend fun readTextFile(
    repoRootPath: String,
    relativePath: String,
    maxBytes: Long = 2L * 1024L * 1024L,
  ): AppResult<String> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val file = PathSafety.resolveSafe(repoRoot, relativePath)
        require(file.exists() && file.isFile) { "File not found: $relativePath" }
        require(file.length() <= maxBytes) {
          "File exceeds inline editor limit (${maxBytes / (1024 * 1024)} MB)."
        }
        val bytes = file.readBytes()
        require(!looksBinary(bytes)) { "Binary files cannot be opened in the text editor." }
        bytes.toString(Charsets.UTF_8)
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Read file")) },
      )
    }

  suspend fun writeTextFile(
    repoRootPath: String,
    relativePath: String,
    content: String,
  ): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val target = PathSafety.resolveSafe(repoRoot, relativePath)
        target.parentFile?.mkdirs()
        val tempFile = File(target.parentFile, ".${target.name}.gitflow.tmp")
        try {
          tempFile.writeText(content, Charsets.UTF_8)
          if (!tempFile.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
          }
        } finally {
          if (tempFile.exists()) tempFile.delete()
        }
        Unit
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Save file")) },
      )
    }

  suspend fun createDirectory(repoRootPath: String, relativePath: String): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val dir = PathSafety.resolveSafe(repoRoot, relativePath)
        require(!dir.exists()) { "Path already exists: $relativePath" }
        check(dir.mkdirs()) { "Unable to create directory: $relativePath" }
        Unit
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Create directory")) },
      )
    }

  suspend fun renameEntry(
    repoRootPath: String,
    oldRelativePath: String,
    newName: String,
  ): AppResult<String> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val source = PathSafety.resolveSafe(repoRoot, oldRelativePath)
        require(source.exists()) { "Entry does not exist: $oldRelativePath" }
        val cleanName = PathSafety.sanitizeFileName(newName)
        val parentRel = oldRelativePath.substringBeforeLast('/', "")
        val newRel = if (parentRel.isBlank()) cleanName else "$parentRel/$cleanName"
        val dest = PathSafety.resolveSafe(repoRoot, newRel)
        require(!dest.exists()) { "Destination already exists: $newRel" }
        check(source.renameTo(dest)) { "Unable to rename $oldRelativePath to $cleanName" }
        newRel
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Rename")) },
      )
    }

  suspend fun deleteEntries(repoRootPath: String, relativePaths: List<String>): AppResult<Unit> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        for (rel in relativePaths) {
          val target = PathSafety.resolveSafe(repoRoot, rel)
          if (target.exists()) {
            if (target.isDirectory) {
              check(target.deleteRecursively()) { "Failed to delete folder: $rel" }
            } else {
              check(target.delete()) { "Failed to delete file: $rel" }
            }
          }
        }
        Unit
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Delete")) },
      )
    }

  private fun looksBinary(bytes: ByteArray): Boolean {
    val sampleLen = minOf(bytes.size, 8192)
    for (i in 0 until sampleLen) {
      if (bytes[i] == 0.toByte()) return true
    }
    return false
  }
}
