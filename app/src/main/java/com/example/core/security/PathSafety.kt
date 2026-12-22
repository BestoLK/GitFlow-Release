package com.example.core.security

import java.io.File
import java.nio.file.Files

/**
 * Security guard against path traversal, `.git` directory tampering, and symlink escapes.
 */
object PathSafety {

  /**
   * Resolves [relativePath] strictly within [repoRoot]. Rejects `..`, absolute paths, null bytes,
   * `.git` metadata targets (unless [allowGitMetadata] is true), and symbolic links pointing outside
   * [repoRoot].
   */
  fun resolveSafe(
    repoRoot: File,
    relativePath: String,
    allowGitMetadata: Boolean = false,
  ): File {
    require(!relativePath.contains('\u0000')) { "Invalid path containing null byte" }
    val sanitized = relativePath.trim().replace('\\', '/').trimStart('/')
    require(sanitized.isNotEmpty()) { "Relative path cannot be empty" }

    val segments = sanitized.split('/').filter { it.isNotEmpty() }
    require(segments.none { it == ".." || it == "." }) {
      "Path traversal segments are prohibited: $relativePath"
    }
    if (!allowGitMetadata && segments.firstOrNull() == ".git") {
      throw SecurityException("Direct access to .git internal metadata is prohibited")
    }

    val rootCanonical = repoRoot.canonicalFile
    val candidate = File(rootCanonical, sanitized)
    val candidateCanonical = candidate.canonicalFile

    val rootPrefix = rootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
    if (candidateCanonical.path != rootCanonical.path && !candidateCanonical.path.startsWith(rootPrefix)) {
      throw SecurityException("Resolved path escapes repository root: $relativePath")
    }

    // Check every existing ancestor up to repoRoot for symlinks escaping repoRoot
    var cursor: File? = candidate
    while (cursor != null && cursor.canonicalFile != rootCanonical) {
      val path = cursor.toPath()
      if (Files.exists(path) && Files.isSymbolicLink(path)) {
        val targetCanonical = cursor.canonicalFile
        if (!targetCanonical.path.startsWith(rootPrefix) && targetCanonical != rootCanonical) {
          throw SecurityException("Symbolic link target escapes repository root: ${cursor.name}")
        }
      }
      cursor = cursor.parentFile
    }

    return candidate
  }

  /**
   * Validates that a child file is not a symlink pointing outside [repoRoot].
   */
  fun isSafeWithinRepo(repoRoot: File, file: File): Boolean {
    return runCatching {
      val rootCanonical = repoRoot.canonicalFile
      val rootPrefix = rootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
      val targetCanonical = file.canonicalFile
      val inside = targetCanonical == rootCanonical || targetCanonical.path.startsWith(rootPrefix)
      if (!inside) return false
      if (Files.isSymbolicLink(file.toPath())) {
        val resolved = Files.readSymbolicLink(file.toPath())
        val resolvedFile = if (resolved.isAbsolute) resolved.toFile() else File(file.parentFile, resolved.toString())
        val resolvedCanonical = resolvedFile.canonicalFile
        resolvedCanonical == rootCanonical || resolvedCanonical.path.startsWith(rootPrefix)
      } else {
        true
      }
    }.getOrDefault(false)
  }

  /**
   * Sanitizes a single directory or file name before creating files from user or SAF input.
   */
  fun sanitizeFileName(name: String): String {
    val cleaned = name.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000]"), "_")
    require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..") {
      "Invalid file or folder name: $name"
    }
    return cleaned
  }
}
