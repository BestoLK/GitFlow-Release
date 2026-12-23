package com.example.git

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.data.git.JGitRepositoryManager
import com.example.domain.models.DiffLineType
import com.example.domain.models.ResetMode
import com.example.domain.repositories.GitAuthor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JGitAdvancedFeaturesTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Unconfined)
  private val manager = JGitRepositoryManager(dispatchers)
  private val author = GitAuthor("Alice Dev", "alice@gitflow.local")

  private fun <T> AppResult<T>.unwrap(): T = (this as AppResult.Success<T>).data

  @Test
  fun `stash save list apply pop and drop roundtrip`() = runTest {
    val repoDir = tempFolder.newFolder("repo_stash")
    manager.initialize(repoDir.absolutePath, "main")
    val file = File(repoDir, "notes.txt")
    file.writeText("base\n")
    manager.stage(repoDir.absolutePath, listOf("notes.txt"))
    manager.commit(repoDir.absolutePath, "base commit", author)

    file.writeText("changed\n")
    File(repoDir, "new-file.txt").writeText("untracked\n")
    val saved = manager.stashSave(repoDir.absolutePath, "work in progress").unwrap()
    assertNotNull(saved)
    assertTrue(saved!!.message.contains("work in progress"))
    assertEquals("base\n", file.readText())
    assertFalse(File(repoDir, "new-file.txt").exists())

    val list = manager.stashList(repoDir.absolutePath).unwrap()
    assertEquals(1, list.size)
    assertEquals("stash@{0}", list[0].ref)
    assertTrue(list[0].message.contains("work in progress"))

    // Apply keeps the stash around.
    assertTrue(manager.stashApply(repoDir.absolutePath, 0) is AppResult.Success)
    assertEquals("changed\n", file.readText())
    assertTrue(File(repoDir, "new-file.txt").exists())
    assertEquals(1, manager.stashList(repoDir.absolutePath).unwrap().size)

    // Clean the working tree and pop - pop applies and drops.
    manager.reset(repoDir.absolutePath, "HEAD", ResetMode.HARD)
    File(repoDir, "new-file.txt").delete()
    assertTrue(manager.stashPop(repoDir.absolutePath, 0) is AppResult.Success)
    assertEquals("changed\n", file.readText())
    assertTrue(File(repoDir, "new-file.txt").exists())
    assertTrue(manager.stashList(repoDir.absolutePath).unwrap().isEmpty())

    // Save another stash and drop it explicitly.
    file.writeText("third\n")
    manager.stashSave(repoDir.absolutePath, "second")
    assertEquals(1, manager.stashList(repoDir.absolutePath).unwrap().size)
    assertTrue(manager.stashDrop(repoDir.absolutePath, 0) is AppResult.Success)
    assertTrue(manager.stashList(repoDir.absolutePath).unwrap().isEmpty())
  }

  @Test
  fun `blame file history follows renames and reflog rewinds`() = runTest {
    val repoDir = tempFolder.newFolder("repo_meta")
    manager.initialize(repoDir.absolutePath, "main")
    val file = File(repoDir, "old.txt")
    file.writeText("line one\n")
    manager.stage(repoDir.absolutePath, listOf("old.txt"))
    manager.commit(repoDir.absolutePath, "first commit", author)

    file.writeText("line one\nline two\n")
    manager.stage(repoDir.absolutePath, listOf("old.txt"))
    manager.commit(repoDir.absolutePath, "second commit", author)

    val renamed = File(repoDir, "new.txt")
    assertTrue(file.renameTo(renamed))
    manager.stage(repoDir.absolutePath, listOf("old.txt", "new.txt"))
    assertTrue(manager.commit(repoDir.absolutePath, "rename to new.txt", author) is AppResult.Success)

    renamed.writeText("line one\nline two\nline three\n")
    manager.stage(repoDir.absolutePath, listOf("new.txt"))
    manager.commit(repoDir.absolutePath, "third commit", author)

    val blame = manager.blame(repoDir.absolutePath, "new.txt").unwrap()
    assertEquals(3, blame.size)
    assertEquals("line three", blame[2].content)
    assertTrue(blame[2].summary.contains("third commit"))
    assertTrue(blame[1].summary.contains("second commit"))
    assertTrue(blame[0].summary.contains("first commit"))

    val history = manager.getFileHistory(repoDir.absolutePath, "new.txt").unwrap()
    val messages = history.map { it.message }
    assertTrue(messages.contains("third commit"))
    assertTrue(messages.contains("rename to new.txt"))
    assertTrue(messages.contains("second commit"))
    assertTrue(messages.contains("first commit"))

    val reflog = manager.getReflog(repoDir.absolutePath, 10).unwrap()
    assertTrue(reflog.size >= 3)
    assertTrue(reflog.first().comment.contains("third commit"))
    val previousSha = reflog.first().oldSha
    assertTrue(manager.reset(repoDir.absolutePath, previousSha, ResetMode.HARD) is AppResult.Success)
    val afterResetLog = manager.getReflog(repoDir.absolutePath, 5).unwrap()
    assertEquals(previousSha, afterResetLog.first().newSha)
    assertEquals("line one\nline two\n", renamed.readText())
  }

  @Test
  fun `getPushDiff and getDiffBetween report added lines`() = runTest {
    val bare = tempFolder.newFolder("remote_diff")
    Git.init().setBare(true).setInitialBranch("main").setDirectory(bare).call().close()
    val repoDir = tempFolder.newFolder("repo_diff")
    manager.initialize(repoDir.absolutePath, "main")
    val file = File(repoDir, "app.txt")
    file.writeText("one\n")
    manager.stage(repoDir.absolutePath, listOf("app.txt"))
    manager.commit(repoDir.absolutePath, "init", author)
    manager.addRemote(repoDir.absolutePath, "origin", bare.toURI().toString())
    assertTrue(manager.push(repoDir.absolutePath, "origin", "main") is AppResult.Success)

    file.writeText("one\ntwo\n")
    manager.stage(repoDir.absolutePath, listOf("app.txt"))
    manager.commit(repoDir.absolutePath, "add two", author)

    val pushDiff = manager.getPushDiff(repoDir.absolutePath, "main").unwrap()
    val added =
      pushDiff.files
        .flatMap { it.hunks }
        .flatMap { it.lines }
        .filter { it.type == DiffLineType.ADDED }
        .map { it.content.trim() }
    assertTrue(added.contains("two"))
    assertFalse(added.contains("one"))

    val betweenSame = manager.getDiffBetween(repoDir.absolutePath, "main", "main").unwrap()
    assertEquals(0, betweenSame.files.size)
    assertTrue(manager.getDiffBetween(repoDir.absolutePath, "does-not-exist", "main") is AppResult.Failure)
  }
}
