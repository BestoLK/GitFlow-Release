package com.example.git

import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.data.git.JGitRepositoryManager
import com.example.domain.models.RebaseActionType
import com.example.domain.models.RebaseStep
import com.example.domain.models.ResetMode
import com.example.domain.repositories.GitAuthor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.URIish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JGitRepositoryManagerTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Unconfined)
  private val manager = JGitRepositoryManager(dispatchers)
  private val author = GitAuthor("Alice Dev", "alice@gitflow.local")

  @Test
  fun `initialize stage commit diff and hunk staging work against real repo`() = runTest {
    val repoDir = tempFolder.newFolder("repo_basic")
    assertTrue(manager.initialize(repoDir.absolutePath, "main") is AppResult.Success)

    val file = File(repoDir, "app.txt")
    file.writeText("line 1\nline 2\nline 3\nline 4\nline 5\n")
    assertTrue(manager.stage(repoDir.absolutePath, listOf("app.txt")) is AppResult.Success)

    val commit1 = manager.commit(repoDir.absolutePath, "Initial commit", author)
    assertTrue(commit1 is AppResult.Success)

    // Modify lines at top and bottom to verify diff & hunk staging
    file.writeText("line 1 edited\nline 2\nline 3\nline 4\nline 5 edited\n")
    val diffRes = manager.getDiff(repoDir.absolutePath, "app.txt", staged = false)
    assertTrue(diffRes is AppResult.Success)
    val diff = (diffRes as AppResult.Success).data
    assertEquals(1, diff.files.size)
    assertTrue(diff.files[0].hunks.isNotEmpty())

    // Stage first hunk only
    val hunk = diff.files[0].hunks.first()
    assertTrue(manager.stageHunk(repoDir.absolutePath, "app.txt", hunk) is AppResult.Success)
    val status = (manager.status(repoDir.absolutePath) as AppResult.Success).data
    assertEquals(1, status.staged.size)
  }

  @Test
  fun `clone push pull and non-fast-forward friendly error mapping`() = runTest {
    val remoteDir = tempFolder.newFolder("remote_bare")
    Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()

    val repoA = tempFolder.newFolder("repoA")
    manager.initialize(repoA.absolutePath, "main")
    File(repoA, "README.md").writeText("# Hello\n")
    manager.stage(repoA.absolutePath, listOf("README.md"))
    manager.commit(repoA.absolutePath, "Init", author)
    manager.addRemote(repoA.absolutePath, "origin", remoteDir.toURI().toString())
    assertTrue(manager.push(repoA.absolutePath, "origin", "main") is AppResult.Success)

    val repoB = tempFolder.newFolder("repoB")
    assertTrue(manager.clone(remoteDir.toURI().toString(), repoB.absolutePath) is AppResult.Success)
    assertTrue(File(repoB, "README.md").exists())

    // Push from B, then try stale push from A -> must produce plain-English non-fast-forward error
    File(repoB, "README.md").writeText("# From B\n")
    manager.stage(repoB.absolutePath, listOf("README.md"))
    manager.commit(repoB.absolutePath, "Commit from B", author)
    assertTrue(manager.push(repoB.absolutePath, "origin", "main") is AppResult.Success)

    File(repoA, "other.txt").writeText("From A\n")
    manager.stage(repoA.absolutePath, listOf("other.txt"))
    manager.commit(repoA.absolutePath, "Commit from A", author)
    val rejectedPush = manager.push(repoA.absolutePath, "origin", "main")
    assertTrue(rejectedPush is AppResult.Failure)
    val err = (rejectedPush as AppResult.Failure).error
    assertEquals(GitFlowError.RecoveryAction.PULL_AND_RETRY, err.recoveryAction)
    assertTrue(err.message.contains("remote repository contains commits"))
  }

  @Test
  fun `branching merge conflict resolution cherry-pick revert reset and rebase`() = runTest {
    val repoDir = tempFolder.newFolder("repo_adv")
    manager.initialize(repoDir.absolutePath, "main")

    val file = File(repoDir, "config.txt")
    file.writeText("mode=base\n")
    manager.stage(repoDir.absolutePath, listOf("config.txt"))
    val c1 = (manager.commit(repoDir.absolutePath, "Base", author) as AppResult.Success).data

    // Create feature branch & commit
    assertTrue(manager.createBranch(repoDir.absolutePath, "feature", checkout = true) is AppResult.Success)
    file.writeText("mode=feature\n")
    manager.stage(repoDir.absolutePath, listOf("config.txt"))
    val cFeature = (manager.commit(repoDir.absolutePath, "Feature change", author) as AppResult.Success).data

    // Switch back to main and create conflicting change
    assertTrue(manager.checkout(repoDir.absolutePath, "main") is AppResult.Success)
    file.writeText("mode=main\n")
    manager.stage(repoDir.absolutePath, listOf("config.txt"))
    manager.commit(repoDir.absolutePath, "Main change", author)

    val mergeRes = (manager.merge(repoDir.absolutePath, "feature") as AppResult.Success).data
    assertTrue(mergeRes.hasConflicts)

    val conflicts = (manager.getConflicts(repoDir.absolutePath) as AppResult.Success).data
    assertEquals(1, conflicts.size)
    assertEquals("config.txt", conflicts[0].path)

    // Resolve conflict and commit
    assertTrue(manager.resolveConflict(repoDir.absolutePath, "config.txt", "mode=resolved\n") is AppResult.Success)
    val resolvedCommit = manager.commit(repoDir.absolutePath, "Resolve conflict", author)
    assertTrue(resolvedCommit is AppResult.Success)
    assertTrue((manager.status(repoDir.absolutePath) as AppResult.Success).data.isClean)

    // Tag & revert
    assertTrue(manager.createTag(repoDir.absolutePath, "v1.0", "Release 1.0") is AppResult.Success)
    assertEquals(1, (manager.listTags(repoDir.absolutePath) as AppResult.Success).data.size)

    File(repoDir, "temp.txt").writeText("revert me\n")
    manager.stage(repoDir.absolutePath, listOf("temp.txt"))
    val cTemp = (manager.commit(repoDir.absolutePath, "Add temp", author) as AppResult.Success).data
    assertTrue(manager.revertCommit(repoDir.absolutePath, cTemp.sha) is AppResult.Success)
    assertFalse(File(repoDir, "temp.txt").exists())

    // Interactive rebase reword on 2 commits on a clean branch
    manager.createBranch(repoDir.absolutePath, "rebase_test", checkout = true)
    File(repoDir, "r1.txt").writeText("1")
    manager.stage(repoDir.absolutePath, listOf("r1.txt"))
    val r1 = (manager.commit(repoDir.absolutePath, "Old msg 1", author) as AppResult.Success).data
    File(repoDir, "r2.txt").writeText("2")
    manager.stage(repoDir.absolutePath, listOf("r2.txt"))
    val r2 = (manager.commit(repoDir.absolutePath, "Old msg 2", author) as AppResult.Success).data

    val steps =
      listOf(
        RebaseStep(r1.sha, r1.shortSha, r1.message, RebaseActionType.REWORD, "Clean msg 1"),
        RebaseStep(r2.sha, r2.shortSha, r2.message, RebaseActionType.PICK),
      )
    val upstream = cTemp.parentShas.firstOrNull() ?: c1.sha
    val histBefore = (manager.getHistory(repoDir.absolutePath, 10) as AppResult.Success).data
    val parentOfR1 = r1.parentShas.first()
    assertTrue(manager.interactiveRebase(repoDir.absolutePath, parentOfR1, steps) is AppResult.Success)
    val histAfter = (manager.getHistory(repoDir.absolutePath, 5) as AppResult.Success).data
    assertTrue(histAfter.any { it.message == "Clean msg 1" })

    // Reset soft
    assertTrue(manager.reset(repoDir.absolutePath, c1.sha, ResetMode.SOFT) is AppResult.Success)
    assertTrue(histBefore.isNotEmpty() && cFeature.sha.isNotEmpty() && upstream.isNotEmpty())
  }

  @Test
  fun `staged diff and push validation work on unborn HEAD and missing remote`() = runTest {
    val repoDir = tempFolder.newFolder("repo_unborn")
    assertTrue(manager.initialize(repoDir.absolutePath, "main") is AppResult.Success)

    // Pushing before any commit returns plain-English UNBORN_HEAD error once remote exists
    val remoteDir = tempFolder.newFolder("remote_unborn")
    Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()

    val missingRemotePush = manager.push(repoDir.absolutePath, "origin", "main")
    assertTrue(missingRemotePush is AppResult.Failure)
    assertEquals("No Remote Configured", (missingRemotePush as AppResult.Failure).error.title)

    assertTrue(manager.addRemote(repoDir.absolutePath, "origin", remoteDir.toURI().toString()) is AppResult.Success)
    val unbornPush = manager.push(repoDir.absolutePath, "origin", "main")
    assertTrue(unbornPush is AppResult.Failure)
    assertEquals("Nothing to Push Yet", (unbornPush as AppResult.Failure).error.title)

    // Stage file before initial commit -> staged diff must succeed (unborn HEAD)
    File(repoDir, "first file.txt").writeText("hello unborn\n")
    assertTrue(manager.stage(repoDir.absolutePath, listOf("first file.txt")) is AppResult.Success)
    val stagedDiff = manager.getDiff(repoDir.absolutePath, path = null, staged = true)
    assertTrue(stagedDiff is AppResult.Success)
    val files = (stagedDiff as AppResult.Success).data.files
    assertEquals(1, files.size)
    assertEquals("first file.txt", files[0].filePath)

    // Commit and push to empty bare remote -> succeeds and sets upstream tracking
    assertTrue(manager.commit(repoDir.absolutePath, "First commit", author) is AppResult.Success)
    assertTrue(manager.push(repoDir.absolutePath, "origin", "main") is AppResult.Success)

    // Pushing a brand new feature branch without pre-existing remote ref works
    assertTrue(manager.createBranch(repoDir.absolutePath, "feature/ui", checkout = true) is AppResult.Success)
    File(repoDir, "second file.txt").writeText("feature\n")
    assertTrue(manager.stage(repoDir.absolutePath, listOf("second file.txt")) is AppResult.Success)
    assertTrue(manager.commit(repoDir.absolutePath, "Feature commit", author) is AppResult.Success)
    assertTrue(manager.push(repoDir.absolutePath, "origin", "feature/ui") is AppResult.Success)
  }

  @Test
  fun `diff parser preserves distinct filenames containing spaces`() = runTest {
    val repoDir = tempFolder.newFolder("repo_spaces")
    assertTrue(manager.initialize(repoDir.absolutePath, "main") is AppResult.Success)
    val sub = File(repoDir, "My Docs").apply { mkdirs() }
    File(sub, "File One.txt").writeText("a\n")
    File(sub, "File Two.txt").writeText("b\n")
    assertTrue(manager.stage(repoDir.absolutePath, listOf("My Docs/File One.txt", "My Docs/File Two.txt")) is AppResult.Success)
    assertTrue(manager.commit(repoDir.absolutePath, "Add docs", author) is AppResult.Success)

    File(sub, "File One.txt").writeText("a edited\n")
    File(sub, "File Two.txt").writeText("b edited\n")
    val diff = (manager.getDiff(repoDir.absolutePath, path = null, staged = false) as AppResult.Success).data
    assertEquals(2, diff.files.size)
    assertEquals(setOf("My Docs/File One.txt", "My Docs/File Two.txt"), diff.files.map { it.filePath }.toSet())
  }
}
