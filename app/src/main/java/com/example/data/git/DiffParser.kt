package com.example.data.git

import com.example.domain.models.DiffHunk
import com.example.domain.models.DiffLine
import com.example.domain.models.DiffLineType
import com.example.domain.models.FileChangeType
import com.example.domain.models.FileDiff
import com.example.domain.models.GitDiff

/**
 * Parses unified Git diff text into structured [FileDiff] and [DiffHunk] records for syntax
 * highlighting and hunk-level staging.
 */
object DiffParser {
  private val hunkHeaderRegex = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@(.*)$""")

  fun parse(rawDiff: String, isStaged: Boolean = false): GitDiff {
    if (rawDiff.isBlank()) return GitDiff()
    val lines = rawDiff.lines()
    val fileDiffs = mutableListOf<FileDiff>()
    var totalAdd = 0
    var totalDel = 0

    var currentPath: String? = null
    var oldPath: String? = null
    var changeType = FileChangeType.MODIFIED
    var isBinary = false
    val currentHunks = mutableListOf<DiffHunk>()
    val currentPatchLines = mutableListOf<String>()

    var activeHunkHeader: String? = null
    var oldStart = 0
    var oldCount = 0
    var newStart = 0
    var newCount = 0
    var oldLineCursor = 0
    var newLineCursor = 0
    val activeHunkLines = mutableListOf<DiffLine>()

    fun flushHunk() {
      val header = activeHunkHeader ?: return
      currentHunks.add(
        DiffHunk(
          index = currentHunks.size,
          header = header,
          oldStart = oldStart,
          oldCount = oldCount,
          newStart = newStart,
          newCount = newCount,
          lines = activeHunkLines.toList(),
        )
      )
      activeHunkHeader = null
      activeHunkLines.clear()
    }

    fun flushFile() {
      flushHunk()
      val path = currentPath ?: return
      fileDiffs.add(
        FileDiff(
          filePath = path,
          oldPath = oldPath,
          changeType = changeType,
          isBinary = isBinary,
          isStaged = isStaged,
          hunks = currentHunks.toList(),
          rawPatch = currentPatchLines.joinToString("\n"),
        )
      )
      currentPath = null
      oldPath = null
      changeType = FileChangeType.MODIFIED
      isBinary = false
      currentHunks.clear()
      currentPatchLines.clear()
    }

    for (line in lines) {
      if (line.startsWith("diff --git ")) {
        flushFile()
        val headerBody = line.removePrefix("diff --git ")
        val parsedPair = parseDiffGitPaths(headerBody)
        currentPath = parsedPair.second ?: parsedPair.first ?: "unknown"
        if (parsedPair.first != null && parsedPair.second != null && parsedPair.first != parsedPair.second) {
          oldPath = parsedPair.first
        }
        currentPatchLines.add(line)
        continue
      }

      if (currentPath == null) continue
      currentPatchLines.add(line)

      when {
        line.startsWith("new file mode") -> changeType = FileChangeType.ADDED
        line.startsWith("deleted file mode") -> changeType = FileChangeType.DELETED
        line.startsWith("rename from ") -> {
          changeType = FileChangeType.RENAMED
          oldPath = unquoteGitPath(line.removePrefix("rename from "))
        }
        line.startsWith("rename to ") -> {
          changeType = FileChangeType.RENAMED
          currentPath = unquoteGitPath(line.removePrefix("rename to "))
        }
        line.startsWith("Binary files ") || line == "GIT binary patch" -> isBinary = true
        line.startsWith("--- ") -> {
          val rawOld = line.removePrefix("--- ").trim()
          if (rawOld != "/dev/null") {
            val cleaned = unquoteGitPath(rawOld).removePrefix("a/")
            if (changeType == FileChangeType.DELETED) {
              currentPath = cleaned
            } else if (oldPath != null) {
              oldPath = cleaned
            }
          }
        }
        line.startsWith("+++ ") -> {
          val rawNew = line.removePrefix("+++ ").trim()
          if (rawNew != "/dev/null") {
            currentPath = unquoteGitPath(rawNew).removePrefix("b/")
          }
        }
        line.startsWith("index ") -> Unit
        line.startsWith("@@ ") -> {
          flushHunk()
          val match = hunkHeaderRegex.matchEntire(line)
          if (match != null) {
            oldStart = match.groupValues[1].toIntOrNull() ?: 1
            oldCount = match.groupValues[2].toIntOrNull() ?: 1
            newStart = match.groupValues[3].toIntOrNull() ?: 1
            newCount = match.groupValues[4].toIntOrNull() ?: 1
            oldLineCursor = oldStart
            newLineCursor = newStart
          }
          activeHunkHeader = line
          activeHunkLines.add(DiffLine(DiffLineType.HEADER, line))
        }
        activeHunkHeader != null -> {
          when {
            line.startsWith("+") -> {
              totalAdd++
              activeHunkLines.add(
                DiffLine(
                  type = DiffLineType.ADDED,
                  content = line.drop(1),
                  oldLineNumber = null,
                  newLineNumber = newLineCursor++,
                )
              )
            }
            line.startsWith("-") -> {
              totalDel++
              activeHunkLines.add(
                DiffLine(
                  type = DiffLineType.REMOVED,
                  content = line.drop(1),
                  oldLineNumber = oldLineCursor++,
                  newLineNumber = null,
                )
              )
            }
            line.startsWith("\\ No newline") -> {
              activeHunkLines.add(DiffLine(DiffLineType.CONTEXT, line))
            }
            else -> {
              activeHunkLines.add(
                DiffLine(
                  type = DiffLineType.CONTEXT,
                  content = if (line.startsWith(" ")) line.drop(1) else line,
                  oldLineNumber = oldLineCursor++,
                  newLineNumber = newLineCursor++,
                )
              )
            }
          }
        }
      }
    }

    flushFile()
    return GitDiff(
      files = fileDiffs,
      totalAdditions = totalAdd,
      totalDeletions = totalDel,
    )
  }

  /**
   * Applies a single [hunk] from working-tree diff onto [baseText] so the resulting file text can
   * be written directly into the Git index object store for selective hunk staging.
   */
  fun applyHunkToText(baseText: String, hunk: DiffHunk): String {
    val baseLines = if (baseText.isEmpty()) emptyList() else baseText.split("\n")
    val zeroBasedStart = (hunk.oldStart - 1).coerceIn(0, baseLines.size)
    val result = mutableListOf<String>()
    result.addAll(baseLines.subList(0, zeroBasedStart))

    var cursor = zeroBasedStart
    for (diffLine in hunk.lines) {
      when (diffLine.type) {
        DiffLineType.HEADER -> Unit
        DiffLineType.CONTEXT -> {
          if (cursor < baseLines.size) {
            result.add(baseLines[cursor])
            cursor++
          } else {
            result.add(diffLine.content)
          }
        }
        DiffLineType.REMOVED -> {
          if (cursor < baseLines.size) {
            cursor++
          }
        }
        DiffLineType.ADDED -> {
          result.add(diffLine.content)
        }
      }
    }
    if (cursor < baseLines.size) {
      result.addAll(baseLines.subList(cursor, baseLines.size))
    }
    return result.joinToString("\n")
  }

  private fun parseDiffGitPaths(body: String): Pair<String?, String?> {
    val trimmed = body.trim()
    val bSepIndex = trimmed.indexOf(" b/")
    if (trimmed.startsWith("a/") && bSepIndex > 2) {
      val aPath = trimmed.substring(2, bSepIndex)
      val bPath = trimmed.substring(bSepIndex + 3)
      return aPath to bPath
    }
    val parts = trimmed.split(" ")
    val aPath = parts.getOrNull(0)?.let(::unquoteGitPath)?.removePrefix("a/")
    val bPath = parts.getOrNull(1)?.let(::unquoteGitPath)?.removePrefix("b/")
    return aPath to bPath
  }

  private fun unquoteGitPath(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      trimmed.substring(1, trimmed.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
    } else {
      trimmed
    }
  }
}
