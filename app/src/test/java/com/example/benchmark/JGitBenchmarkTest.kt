package com.example.benchmark

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.merge.ResolveMerger
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.URIish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Mandatory Git engine evaluation benchmark (Step 2 / Milestone 0).
 * Benchmarks all 12 core Git operations on JGit 6.10.0 across small and medium repositories,
 * recording duration and peak memory delta.
 */
class JGitBenchmarkTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val author = PersonIdent("GitFlow Benchmark", "bench@gitflow.local")

  private data class BenchmarkResult(
    val operation: String,
    val smallMs: Long,
    val mediumMs: Long,
    val peakDeltaKb: Long,
  )

  private inline fun <T> measureOp(block: () -> T): Pair<T, Pair<Long, Long>> {
    val runtime = Runtime.getRuntime()
    System.gc()
    val beforeMem = runtime.totalMemory() - runtime.freeMemory()
    val startNs = System.nanoTime()
    val result = block()
    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
    val afterMem = runtime.totalMemory() - runtime.freeMemory()
    val deltaKb = ((afterMem - beforeMem) / 1024L).coerceAtLeast(0L)
    return result to (elapsedMs to deltaKb)
  }

  @Test
  fun `benchmark all 12 jgit operations on small and medium repositories`() {
    val smallResults = runFullSuite("small", fileCount = 15, linesPerFile = 25)
    val mediumResults = runFullSuite("medium", fileCount = 200, linesPerFile = 80)

    val report = StringBuilder()
    report.appendLine("=== JGit 6.10.0 Android Benchmark Report ===")
    report.appendLine(
      String.format(
        "%-26s | %9s | %10s | %12s",
        "Operation",
        "Small(ms)",
        "Medium(ms)",
        "PeakDeltaKB",
      )
    )
    report.appendLine("-".repeat(66))
    for (i in smallResults.indices) {
      val s = smallResults[i]
      val m = mediumResults[i]
      report.appendLine(
        String.format(
          "%-26s | %9d | %10d | %12d",
          s.operation,
          s.smallMs,
          m.smallMs,
          maxOf(s.peakDeltaKb, m.peakDeltaKb),
        )
      )
    }
    println(report.toString())
    assertEquals(12, smallResults.size)
    assertEquals(12, mediumResults.size)
  }

  private fun runFullSuite(label: String, fileCount: Int, linesPerFile: Int): List<BenchmarkResult> {
    val metrics = mutableListOf<BenchmarkResult>()
    val remoteDir = tempFolder.newFolder("remote_$label")
    val workDir = tempFolder.newFolder("work_$label")
    val cloneDir = tempFolder.newFolder("clone_$label")

    // Bare remote repository for clone/fetch/pull/push
    Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()

    // 1. Initialize repository
    val (git, initPerf) =
      measureOp {
        Git.init().setInitialBranch("main").setDirectory(workDir).call()
      }
    metrics.add(BenchmarkResult("1. Initialize repository", initPerf.first, 0L, initPerf.second))

    git.use { repoGit ->
      // 3. Add files
      val (_, addFilesPerf) =
        measureOp {
          val srcDir = File(workDir, "src")
          srcDir.mkdirs()
          for (i in 1..fileCount) {
            val file = File(srcDir, "Module$i.kt")
            val content = buildString {
              appendLine("package com.bench.mod$i")
              for (l in 1..linesPerFile) {
                appendLine("fun compute${i}_$l(x: Int): Int = x * $l + $i")
              }
            }
            file.writeText(content)
          }
          File(workDir, "README.md").writeText("# Benchmark $label\nInitial version\n")
        }
      metrics.add(
        BenchmarkResult("3. Add files", addFilesPerf.first, 0L, addFilesPerf.second)
      )

      // 4. Stage changes
      val (_, stagePerf) = measureOp { repoGit.add().addFilepattern(".").call() }
      metrics.add(BenchmarkResult("4. Stage changes", stagePerf.first, 0L, stagePerf.second))

      // 5. Create commits
      val (_, commitPerf) =
        measureOp {
          repoGit.commit().setAuthor(author).setCommitter(author).setMessage("Initial commit").call()
        }
      metrics.add(BenchmarkResult("5. Create commits", commitPerf.first, 0L, commitPerf.second))

      // Add remote and push initial main
      repoGit
        .remoteAdd()
        .setName("origin")
        .setUri(URIish(remoteDir.toURI().toString()))
        .call()
      repoGit.push().setRemote("origin").add("main").call()

      // 2. Clone repository
      val (clonedGit, clonePerf) =
        measureOp {
          Git.cloneRepository()
            .setURI(remoteDir.toURI().toString())
            .setBranch("main")
            .setDirectory(cloneDir)
            .call()
        }
      metrics.add(BenchmarkResult("2. Clone repository", clonePerf.first, 0L, clonePerf.second))

      clonedGit.use { clone ->
        // 6. Create branches
        val (_, branchPerf) =
          measureOp { repoGit.branchCreate().setName("feature/perf").call() }
        metrics.add(BenchmarkResult("6. Create branches", branchPerf.first, 0L, branchPerf.second))

        // 7. Checkout branches
        val (_, checkoutPerf) =
          measureOp { repoGit.checkout().setName("feature/perf").call() }
        metrics.add(
          BenchmarkResult("7. Checkout branches", checkoutPerf.first, 0L, checkoutPerf.second)
        )

        // Modify file on feature branch & commit
        val targetFile = File(workDir, "README.md")
        targetFile.writeText("# Benchmark $label\nFeature branch line\n")
        repoGit.add().addFilepattern("README.md").call()
        repoGit
          .commit()
          .setAuthor(author)
          .setCommitter(author)
          .setMessage("Feature update")
          .call()

        // 11. Generate diffs (between HEAD~1 and HEAD)
        val (diffText, diffPerf) =
          measureOp {
            val revWalk = RevWalk(repoGit.repository)
            val headCommit = revWalk.parseCommit(repoGit.repository.resolve("HEAD"))
            val parentCommit = revWalk.parseCommit(headCommit.getParent(0).id)
            val out = ByteArrayOutputStream()
            DiffFormatter(out).use { formatter ->
              formatter.setRepository(repoGit.repository)
              formatter.format(parentCommit.tree, headCommit.tree)
            }
            revWalk.close()
            out.toString(Charsets.UTF_8)
          }
        assertTrue(diffText.contains("Feature branch line"))
        metrics.add(BenchmarkResult("11. Generate diffs", diffPerf.first, 0L, diffPerf.second))

        // 8. Merge branches (clean fast-forward or merge back to main)
        repoGit.checkout().setName("main").call()
        val (mergeRes, mergePerf) =
          measureOp {
            val featureId = repoGit.repository.resolve("feature/perf")
            repoGit.merge().include(featureId).call()
          }
        assertTrue(mergeRes.mergeStatus.isSuccessful)
        metrics.add(BenchmarkResult("8. Merge branches", mergePerf.first, 0L, mergePerf.second))

        // 10. Push changes
        val (_, pushPerf) =
          measureOp { repoGit.push().setRemote("origin").add("main").call() }
        metrics.add(BenchmarkResult("10. Push changes", pushPerf.first, 0L, pushPerf.second))

        // 9. Fetch and pull in clone
        val (_, fetchPullPerf) =
          measureOp {
            clone.fetch().setRemote("origin").call()
            clone.pull().setRemote("origin").setRemoteBranchName("main").call()
          }
        metrics.add(
          BenchmarkResult("9. Fetch and pull", fetchPullPerf.first, 0L, fetchPullPerf.second)
        )
        assertTrue(File(cloneDir, "README.md").readText().contains("Feature branch line"))

        // 12. Resolve merge conflicts
        // Create divergent commit in clone on README.md, push to origin, and create conflicting local commit
        File(cloneDir, "README.md").writeText("# Benchmark $label\nRemote conflicting line\n")
        clone.add().addFilepattern("README.md").call()
        clone.commit().setAuthor(author).setCommitter(author).setMessage("Remote conflict").call()
        clone.push().setRemote("origin").add("main").call()

        File(workDir, "README.md").writeText("# Benchmark $label\nLocal conflicting line\n")
        repoGit.add().addFilepattern("README.md").call()
        repoGit.commit().setAuthor(author).setCommitter(author).setMessage("Local conflict").call()

        val (_, conflictPerf) =
          measureOp {
            repoGit.fetch().setRemote("origin").call()
            val remoteHead = repoGit.repository.resolve("origin/main")
            val conflictMerge = repoGit.merge().include(remoteHead).call()
            assertEquals(MergeResult.MergeStatus.CONFLICTING, conflictMerge.mergeStatus)
            assertTrue(repoGit.status().call().conflicting.contains("README.md"))

            // Resolve conflict programmatically (both/ours/theirs or custom merged content)
            File(workDir, "README.md")
              .writeText("# Benchmark $label\nResolved both lines cleanly\n")
            repoGit.add().addFilepattern("README.md").call()
            repoGit
              .commit()
              .setAuthor(author)
              .setCommitter(author)
              .setMessage("Resolve merge conflict in README.md")
              .call()
          }
        assertFalse(repoGit.status().call().hasUncommittedChanges())
        assertTrue(Files.exists(File(workDir, "README.md").toPath()))
        metrics.add(
          BenchmarkResult("12. Resolve merge conflicts", conflictPerf.first, 0L, conflictPerf.second)
        )
      }
    }

    // Reorder metrics to 1..12 sequence
    return metrics.sortedBy { it.operation.substringBefore(".").toInt() }
  }
}
