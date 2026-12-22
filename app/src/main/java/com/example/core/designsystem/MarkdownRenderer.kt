package com.example.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

enum class MdTableAlign {
  LEFT,
  CENTER,
  RIGHT,
}

data class MdListItem(
  val marker: String,
  val indentLevel: Int,
  val text: String,
)

sealed interface MdBlock {
  data class Heading(val level: Int, val text: String) : MdBlock

  data class Paragraph(val text: String) : MdBlock

  data class CodeBlock(val language: String, val code: String, val isClosed: Boolean = true) : MdBlock

  data class Table(
    val headers: List<String>,
    val alignments: List<MdTableAlign>,
    val rows: List<List<String>>,
  ) : MdBlock

  data class ListBlock(val ordered: Boolean, val items: List<MdListItem>) : MdBlock

  data class BlockQuote(val text: String) : MdBlock

  data object HorizontalRule : MdBlock
}

internal object MarkdownParser {
  private val headingRegex = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
  private val fenceRegex = Regex("""^\s*(`{3,}|~{3,})\s*([A-Za-z0-9_+#.-]*)\s*$""")
  private val hrRegex = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
  private val unorderedItemRegex = Regex("""^(\s*)([-*+•])\s+(.*)$""")
  private val orderedItemRegex = Regex("""^(\s*)(\d+[.)])\s+(.*)$""")
  private val tableSeparatorCellRegex = Regex("""^:?-{2,}:?$""")

  fun parseBlocks(markdown: String): List<MdBlock> {
    if (markdown.isBlank()) return emptyList()
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
    val blocks = mutableListOf<MdBlock>()
    var i = 0

    while (i < lines.size) {
      val line = lines[i]
      if (line.isBlank()) {
        i++
        continue
      }

      // 1. Fenced code block (supports unclosed fence while streaming)
      val fenceMatch = fenceRegex.matchEntire(line)
      if (fenceMatch != null) {
        val fenceMarker = fenceMatch.groupValues[1]
        val fenceChar = fenceMarker.first()
        val fenceLen = fenceMarker.length
        val lang = fenceMatch.groupValues[2].trim()
        val codeLines = mutableListOf<String>()
        var closed = false
        i++
        while (i < lines.size) {
          val candidate = lines[i].trimEnd()
          val stripped = candidate.trimStart()
          if (stripped.length >= fenceLen && stripped.all { it == fenceChar }) {
            closed = true
            i++
            break
          }
          codeLines.add(lines[i])
          i++
        }
        blocks.add(
          MdBlock.CodeBlock(
            language = lang,
            code = codeLines.joinToString("\n"),
            isClosed = closed,
          )
        )
        continue
      }

      // 2. ATX Heading
      val headingMatch = headingRegex.matchEntire(line.trim())
      if (headingMatch != null) {
        blocks.add(
          MdBlock.Heading(
            level = headingMatch.groupValues[1].length.coerceIn(1, 6),
            text = headingMatch.groupValues[2].trim(),
          )
        )
        i++
        continue
      }

      // 3. Horizontal rule
      if (hrRegex.matches(line)) {
        blocks.add(MdBlock.HorizontalRule)
        i++
        continue
      }

      // 4. Markdown pipe table (header row + separator row)
      if (i + 1 < lines.size && isPotentialTableRow(line) && isTableSeparatorRow(lines[i + 1])) {
        val headers = splitTableRow(line)
        val alignments = parseAlignments(lines[i + 1], headers.size)
        i += 2
        val rows = mutableListOf<List<String>>()
        while (i < lines.size && isPotentialTableRow(lines[i]) && !isTableSeparatorRow(lines[i])) {
          val cells = splitTableRow(lines[i])
          if (cells.isNotEmpty()) {
            val normalized =
              List(headers.size) { colIdx -> cells.getOrElse(colIdx) { "" } }
            rows.add(normalized)
          }
          i++
        }
        blocks.add(MdBlock.Table(headers = headers, alignments = alignments, rows = rows))
        continue
      }

      // 5. Blockquote
      if (line.trimStart().startsWith(">")) {
        val quoteLines = mutableListOf<String>()
        while (i < lines.size && lines[i].trimStart().startsWith(">")) {
          quoteLines.add(lines[i].trimStart().removePrefix(">").removePrefix(" "))
          i++
        }
        blocks.add(MdBlock.BlockQuote(quoteLines.joinToString("\n").trim()))
        continue
      }

      // 6. Ordered or unordered list
      val unorderedMatch = unorderedItemRegex.matchEntire(line)
      val orderedMatch = orderedItemRegex.matchEntire(line)
      if (unorderedMatch != null || orderedMatch != null) {
        val isOrdered = orderedMatch != null
        val items = mutableListOf<MdListItem>()
        while (i < lines.size) {
          val cur = lines[i]
          if (cur.isBlank()) break
          val u = unorderedItemRegex.matchEntire(cur)
          val o = orderedItemRegex.matchEntire(cur)
          if (isOrdered && o != null) {
            val indent = o.groupValues[1].length / 2
            items.add(MdListItem(marker = o.groupValues[2], indentLevel = indent, text = o.groupValues[3].trim()))
            i++
          } else if (!isOrdered && u != null) {
            val indent = u.groupValues[1].length / 2
            val bullet = if (indent % 2 == 0) "•" else "◦"
            items.add(MdListItem(marker = bullet, indentLevel = indent, text = u.groupValues[3].trim()))
            i++
          } else if (cur.startsWith("  ") && items.isNotEmpty() && !fenceRegex.matches(cur)) {
            val prev = items.removeAt(items.lastIndex)
            items.add(prev.copy(text = "${prev.text} ${cur.trim()}"))
            i++
          } else {
            break
          }
        }
        blocks.add(MdBlock.ListBlock(ordered = isOrdered, items = items))
        continue
      }

      // 7. Paragraph (stops before headings, fences, lists, blockquotes, hr, or table start)
      val paraLines = mutableListOf<String>()
      while (i < lines.size) {
        val cur = lines[i]
        if (cur.isBlank()) break
        if (
          fenceRegex.matches(cur) ||
          headingRegex.matches(cur.trim()) ||
          hrRegex.matches(cur) ||
          cur.trimStart().startsWith(">") ||
          unorderedItemRegex.matches(cur) ||
          orderedItemRegex.matches(cur)
        ) {
          break
        }
        if (i + 1 < lines.size && isPotentialTableRow(cur) && isTableSeparatorRow(lines[i + 1])) {
          break
        }
        paraLines.add(cur.trim())
        i++
      }
      if (paraLines.isNotEmpty()) {
        blocks.add(MdBlock.Paragraph(paraLines.joinToString("\n")))
      }
    }
    return blocks
  }

  private fun isPotentialTableRow(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('|')) return false
    return splitTableRow(trimmed).isNotEmpty()
  }

  private fun isTableSeparatorRow(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('|') && !trimmed.contains("---")) return false
    val cells = splitTableRow(trimmed)
    return cells.isNotEmpty() && cells.all { tableSeparatorCellRegex.matches(it) }
  }

  private fun splitTableRow(line: String): List<String> {
    var trimmed = line.trim()
    if (trimmed.startsWith("|")) trimmed = trimmed.substring(1)
    if (trimmed.endsWith("|")) trimmed = trimmed.dropLast(1)
    if (trimmed.isBlank()) return emptyList()
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var inCode = false
    var i = 0
    while (i < trimmed.length) {
      val ch = trimmed[i]
      when {
        ch == '\\' && i + 1 < trimmed.length -> {
          current.append(trimmed[i + 1])
          i += 2
        }
        ch == '`' -> {
          inCode = !inCode
          current.append(ch)
          i++
        }
        ch == '|' && !inCode -> {
          cells.add(current.toString().trim())
          current.clear()
          i++
        }
        else -> {
          current.append(ch)
          i++
        }
      }
    }
    cells.add(current.toString().trim())
    return cells
  }

  private fun parseAlignments(separatorLine: String, colCount: Int): List<MdTableAlign> {
    val cells = splitTableRow(separatorLine)
    return List(colCount) { idx ->
      val cell = cells.getOrElse(idx) { "---" }
      val left = cell.startsWith(":")
      val right = cell.endsWith(":")
      when {
        left && right -> MdTableAlign.CENTER
        right -> MdTableAlign.RIGHT
        else -> MdTableAlign.LEFT
      }
    }
  }
}

data class MdInlineStyleTokens(
  val codeColor: Color,
  val codeBackground: Color,
  val linkColor: Color,
)

fun buildMarkdownInlineAnnotatedString(
  text: String,
  tokens: MdInlineStyleTokens,
): AnnotatedString = buildAnnotatedString {
  var i = 0
  val n = text.length

  while (i < n) {
    // Escaped markdown characters
    if (text[i] == '\\' && i + 1 < n && text[i + 1] in "\\`*_{}[]()#+-.!|~") {
      append(text[i + 1])
      i += 2
      continue
    }

    // Inline code (`...` or ``...``)
    if (text[i] == '`') {
      var tickCount = 0
      while (i + tickCount < n && text[i + tickCount] == '`') tickCount++
      val closeFence = "`".repeat(tickCount)
      val closeIdx = text.indexOf(closeFence, startIndex = i + tickCount)
      if (closeIdx != -1) {
        val codeContent = text.substring(i + tickCount, closeIdx)
        val start = length
        append(codeContent)
        addStyle(
          SpanStyle(
            fontFamily = JetBrainsMonoFamily,
            fontSize = 12.5.sp,
            color = tokens.codeColor,
            background = tokens.codeBackground,
          ),
          start,
          length,
        )
        i = closeIdx + tickCount
        continue
      }
    }

    // Markdown link [label](url)
    if (text[i] == '[') {
      val closeBracket = text.indexOf(']', startIndex = i + 1)
      if (closeBracket != -1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
        val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
        if (closeParen != -1) {
          val label = text.substring(i + 1, closeBracket)
          val start = length
          append(buildMarkdownInlineAnnotatedString(label, tokens))
          addStyle(
            SpanStyle(
              color = tokens.linkColor,
              textDecoration = TextDecoration.Underline,
              fontWeight = FontWeight.Medium,
            ),
            start,
            length,
          )
          i = closeParen + 1
          continue
        }
      }
    }

    // Bold + Italic (***text*** or ___text___)
    if (text.startsWith("***", i) || text.startsWith("___", i)) {
      val delim = text.substring(i, i + 3)
      val endIdx = text.indexOf(delim, startIndex = i + 3)
      if (endIdx > i + 3) {
        val inner = text.substring(i + 3, endIdx)
        val start = length
        append(buildMarkdownInlineAnnotatedString(inner, tokens))
        addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), start, length)
        i = endIdx + 3
        continue
      }
    }

    // Bold (**text** or __text__)
    if (text.startsWith("**", i) || text.startsWith("__", i)) {
      val delim = text.substring(i, i + 2)
      val endIdx = text.indexOf(delim, startIndex = i + 2)
      if (endIdx > i + 2) {
        val inner = text.substring(i + 2, endIdx)
        val start = length
        append(buildMarkdownInlineAnnotatedString(inner, tokens))
        addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
        i = endIdx + 2
        continue
      }
    }

    // Strikethrough (~~text~~)
    if (text.startsWith("~~", i)) {
      val endIdx = text.indexOf("~~", startIndex = i + 2)
      if (endIdx > i + 2) {
        val inner = text.substring(i + 2, endIdx)
        val start = length
        append(buildMarkdownInlineAnnotatedString(inner, tokens))
        addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, length)
        i = endIdx + 2
        continue
      }
    }

    // Italic (*text* or _text_ at word boundaries so snake_case is preserved!)
    if (text[i] == '*' || text[i] == '_') {
      val delim = text[i]
      val prevIsWord = i > 0 && text[i - 1].isLetterOrDigit()
      val nextIsSpace = i + 1 >= n || text[i + 1].isWhitespace()
      val canOpen = !(delim == '_' && prevIsWord) && !nextIsSpace
      if (canOpen) {
        var searchFrom = i + 1
        var matchedEnd = -1
        while (searchFrom < n) {
          val candidate = text.indexOf(delim, startIndex = searchFrom)
          if (candidate == -1) break
          val beforeCandidateSpace = text[candidate - 1].isWhitespace()
          val afterCandidateWord = candidate + 1 < n && text[candidate + 1].isLetterOrDigit()
          if (!beforeCandidateSpace && !(delim == '_' && afterCandidateWord)) {
            matchedEnd = candidate
            break
          }
          searchFrom = candidate + 1
        }
        if (matchedEnd > i + 1) {
          val inner = text.substring(i + 1, matchedEnd)
          val start = length
          append(buildMarkdownInlineAnnotatedString(inner, tokens))
          addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
          i = matchedEnd + 1
          continue
        }
      }
    }

    append(text[i])
    i++
  }
}

@Composable
fun MarkdownContent(
  markdown: String,
  modifier: Modifier = Modifier,
) {
  val ext = GitFlowPalette.colors
  val primary = MaterialTheme.colorScheme.primary
  val onSurface = MaterialTheme.colorScheme.onSurface
  val inlineTokens =
    remember(ext, primary) {
      MdInlineStyleTokens(
        codeColor = primary,
        codeBackground = ext.surfaceElevated,
        linkColor = primary,
      )
    }
  val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }

  SelectionContainer(modifier = modifier) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      blocks.forEach { block ->
        when (block) {
          is MdBlock.Heading -> {
            val headingStyle =
              when (block.level) {
                1 ->
                  TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    lineHeight = 25.sp,
                    color = onSurface,
                  )
                2 ->
                  TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.5.sp,
                    lineHeight = 22.sp,
                    color = onSurface,
                  )
                3 ->
                  TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = primary,
                  )
                else ->
                  TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    color = onSurface,
                  )
              }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text = buildMarkdownInlineAnnotatedString(block.text, inlineTokens),
                style = headingStyle,
              )
              if (block.level <= 2) {
                HorizontalDivider(color = ext.border.copy(alpha = 0.7f), thickness = 1.dp)
              }
            }
          }

          is MdBlock.Paragraph -> {
            Text(
              text = buildMarkdownInlineAnnotatedString(block.text, inlineTokens),
              style = MaterialTheme.typography.bodyMedium.copy(color = onSurface),
            )
          }

          is MdBlock.CodeBlock -> {
            MarkdownCodeBlockCard(language = block.language, code = block.code, isClosed = block.isClosed)
          }

          is MdBlock.Table -> {
            MarkdownTableCard(table = block, inlineTokens = inlineTokens)
          }

          is MdBlock.ListBlock -> {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
              block.items.forEach { item ->
                Row(
                  modifier = Modifier.fillMaxWidth().padding(start = (item.indentLevel * 12).dp),
                  verticalAlignment = Alignment.Top,
                ) {
                  Text(
                    text = item.marker,
                    style =
                      MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = primary,
                      ),
                    modifier = Modifier.widthIn(min = 18.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = buildMarkdownInlineAnnotatedString(item.text, inlineTokens),
                    style = MaterialTheme.typography.bodyMedium.copy(color = onSurface),
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          is MdBlock.BlockQuote -> {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .height(IntrinsicSize.Min)
                  .clip(RoundedCornerShape(6.dp))
                  .background(ext.surfaceElevated.copy(alpha = 0.65f)),
            ) {
              Box(
                modifier =
                  Modifier.width(3.dp)
                    .fillMaxHeight()
                    .background(primary),
              )
              Text(
                text = buildMarkdownInlineAnnotatedString(block.text, inlineTokens),
                style = MaterialTheme.typography.bodyMedium.copy(color = ext.textMuted),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              )
            }
          }

          MdBlock.HorizontalRule -> {
            HorizontalDivider(color = ext.border, thickness = 1.dp)
          }
        }
      }
    }
  }
}

@Composable
private fun MarkdownCodeBlockCard(
  language: String,
  code: String,
  isClosed: Boolean,
) {
  val ext = GitFlowPalette.colors
  val clipboard = LocalClipboardManager.current
  var copied by remember { mutableStateOf(false) }

  LaunchedEffect(copied) {
    if (copied) {
      delay(1500)
      copied = false
    }
  }

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(ext.canvas)
        .border(1.dp, ext.borderStrong, RoundedCornerShape(8.dp)),
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(ext.surfaceElevated)
          .padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = language.ifBlank { "code" } + if (!isClosed) " · streaming" else "",
        style = MaterialTheme.typography.labelSmall,
        color = ext.textMuted,
      )
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
          Modifier.clip(RoundedCornerShape(4.dp))
            .clickable {
              clipboard.setText(AnnotatedString(code))
              copied = true
            }
            .padding(horizontal = 6.dp, vertical = 2.dp),
      ) {
        Icon(
          imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
          contentDescription = if (copied) "Copied code" else "Copy code",
          tint = if (copied) ext.added else ext.textMuted,
          modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
          text = if (copied) "Copied" else "Copy",
          style = MaterialTheme.typography.labelSmall,
          color = if (copied) ext.added else ext.textMuted,
        )
      }
    }
    HorizontalDivider(color = ext.border, thickness = 1.dp)
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
      Text(
        text = code,
        style =
          TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurface,
          ),
      )
    }
  }
}

@Composable
private fun MarkdownTableCard(
  table: MdBlock.Table,
  inlineTokens: MdInlineStyleTokens,
) {
  val ext = GitFlowPalette.colors
  val onSurface = MaterialTheme.colorScheme.onSurface
  val colWidths =
    remember(table) {
      table.headers.indices.map { colIdx ->
        val headerLen = table.headers.getOrNull(colIdx)?.length ?: 6
        val maxCellLen = table.rows.maxOfOrNull { it.getOrNull(colIdx)?.length ?: 0 } ?: 0
        val longest = maxOf(headerLen, maxCellLen).coerceIn(8, 34)
        (longest * 7.8f + 24f).dp.coerceIn(92.dp, 240.dp)
      }
    }

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .border(1.dp, ext.borderStrong, RoundedCornerShape(8.dp))
        .background(ext.canvas)
        .horizontalScroll(rememberScrollState()),
  ) {
    Column {
      // Table Header
      Row(modifier = Modifier.background(ext.surfaceElevated)) {
        table.headers.forEachIndexed { idx, header ->
          val align =
            when (table.alignments.getOrElse(idx) { MdTableAlign.LEFT }) {
              MdTableAlign.CENTER -> TextAlign.Center
              MdTableAlign.RIGHT -> TextAlign.End
              MdTableAlign.LEFT -> TextAlign.Start
            }
          Box(
            modifier =
              Modifier.width(colWidths[idx])
                .padding(horizontal = 10.dp, vertical = 8.dp),
          ) {
            Text(
              text = buildMarkdownInlineAnnotatedString(header, inlineTokens),
              style =
                MaterialTheme.typography.labelLarge.copy(
                  fontFamily = SpaceGroteskFamily,
                  color = onSurface,
                ),
              textAlign = align,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
      HorizontalDivider(color = ext.borderStrong, thickness = 1.dp)

      // Table Rows
      table.rows.forEachIndexed { rowIdx, row ->
        val rowBg = if (rowIdx % 2 == 1) ext.surfaceSubtle.copy(alpha = 0.55f) else Color.Transparent
        Row(modifier = Modifier.background(rowBg)) {
          row.forEachIndexed { colIdx, cell ->
            val align =
              when (table.alignments.getOrElse(colIdx) { MdTableAlign.LEFT }) {
                MdTableAlign.CENTER -> TextAlign.Center
                MdTableAlign.RIGHT -> TextAlign.End
                MdTableAlign.LEFT -> TextAlign.Start
              }
            Box(
              modifier =
                Modifier.width(colWidths[colIdx])
                  .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
              Text(
                text = buildMarkdownInlineAnnotatedString(cell, inlineTokens),
                style = MaterialTheme.typography.bodyMedium.copy(color = onSurface),
                textAlign = align,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
        if (rowIdx < table.rows.lastIndex) {
          HorizontalDivider(color = ext.border.copy(alpha = 0.7f), thickness = 1.dp)
        }
      }
    }
  }
}
