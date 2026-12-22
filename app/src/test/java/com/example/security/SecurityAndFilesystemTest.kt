package com.example.security

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.filesystem.FileOperations
import com.example.core.security.PathSafety
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SecurityAndFilesystemTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Unconfined)
  private val fileOps = FileOperations(dispatchers)

  @Test(expected = IllegalArgumentException::class)
  fun `path safety rejects parent traversal`() {
    val root = tempFolder.newFolder("repo")
    PathSafety.resolveSafe(root, "../outside.txt")
  }

  @Test(expected = SecurityException::class)
  fun `path safety blocks git metadata tampering`() {
    val root = tempFolder.newFolder("repo_git")
    PathSafety.resolveSafe(root, ".git/config")
  }

  @Test
  fun `path safety blocks symbolic link escaping repository root`() {
    val root = tempFolder.newFolder("repo_sym")
    val outside = tempFolder.newFile("secret_outside.txt").apply { writeText("TOP_SECRET") }
    val link = File(root, "escape_link.txt")
    Files.createSymbolicLink(link.toPath(), outside.toPath())

    assertFalse(PathSafety.isSafeWithinRepo(root, link))
  }

  @Test
  fun `file operations handle large directory listing and crud`() = runTest {
    val root = tempFolder.newFolder("repo_files")
    assertTrue(fileOps.createDirectory(root.absolutePath, "src/pkg") is AppResult.Success)
    for (i in 1..120) {
      File(root, "src/pkg/File$i.kt").writeText("val x = $i")
    }

    val listed = (fileOps.listAllFilesRecursive(root.absolutePath) as AppResult.Success).data
    assertEquals(120, listed.size)

    val renamed = (fileOps.renameEntry(root.absolutePath, "src/pkg/File1.kt", "Renamed.kt") as AppResult.Success).data
    assertEquals("src/pkg/Renamed.kt", renamed)
    assertTrue(fileOps.readTextFile(root.absolutePath, "src/pkg/Renamed.kt") is AppResult.Success)
  }
}
