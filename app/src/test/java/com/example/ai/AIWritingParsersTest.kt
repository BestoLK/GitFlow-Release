package com.example.ai

import com.example.ai.generation.AIWritingParsers
import com.example.ai.generation.toPromptText
import com.example.domain.models.DiffHunk
import com.example.domain.models.DiffLine
import com.example.domain.models.DiffLineType
import com.example.domain.models.FileChangeType
import com.example.domain.models.FileDiff
import com.example.domain.models.GitDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AIWritingParsersTest {

  @Test
  fun `cleans fenced and quoted commit messages`() {
    assertEquals(
      "feat(update): add update dialog",
      AIWritingParsers.cleanCommitMessage("```\nfeat(update): add update dialog\n```"),
    )
    assertEquals(
      "fix: handle empty diff",
      AIWritingParsers.cleanCommitMessage("  \"fix: handle empty diff\"  "),
    )
    assertEquals(
      "chore: tidy files\n\n- remove unused imports",
      AIWritingParsers.cleanCommitMessage("chore: tidy files\n\n- remove unused imports\n"),
    )
  }

  @Test
  fun `parses title and body format and falls back to first line`() {
    val pr =
      AIWritingParsers.parsePullRequest(
        "TITLE: Add built-in updater dialog\nBODY:\n## Summary\n- Shows version\n- Download button"
      )
    assertNotNull(pr)
    assertEquals("Add built-in updater dialog", pr!!.title)
    assertTrue(pr.body.contains("## Summary"))
    assertTrue(pr.body.contains("- Download button"))

    val fallback = AIWritingParsers.parsePullRequest("Simple title\nBody line")
    assertNotNull(fallback)
    assertEquals("Simple title", fallback!!.title)
    assertEquals("Body line", fallback.body)
  }

  @Test
  fun `formats git diff into prompt text`() {
    val diff =
      GitDiff(
        files =
          listOf(
            FileDiff(
              filePath = "src/App.kt",
              changeType = FileChangeType.MODIFIED,
              hunks =
                listOf(
                  DiffHunk(
                    index = 0,
                    header = "@@ -1,1 +1,2 @@",
                    oldStart = 1,
                    oldCount = 1,
                    newStart = 1,
                    newCount = 2,
                    lines =
                      listOf(
                        DiffLine(DiffLineType.CONTEXT, "fun main() {"),
                        DiffLine(DiffLineType.ADDED, "  println(\"hi\")"),
                      ),
                  )
                ),
            )
          ),
        totalAdditions = 1,
      )
    val text = diff.toPromptText()
    assertTrue(text.contains("File: src/App.kt (modified)"))
    assertTrue(text.contains("+  println(\"hi\")"))
    assertTrue(GitDiff().toPromptText().isEmpty())
  }
}
