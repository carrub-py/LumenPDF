package com.lumenpdf.reader.markdown

import com.lumenpdf.reader.model.ReadingTheme
import java.text.Normalizer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class MarkdownHeading(
  val index: Int,
  val level: Int,
  val text: String,
  val id: String,
  val line: Int,
)

data class MarkdownFrontmatter(
  val title: String? = null,
  val author: String? = null,
  val date: String? = null,
  val tags: List<String> = emptyList(),
)

data class ParsedMarkdownDoc(
  val htmlBody: String,
  val headings: List<MarkdownHeading>,
  val frontmatter: MarkdownFrontmatter,
  val plainText: String,
  val sectionsPlainText: List<String>,
  val wordCount: Int,
  val estimatedReadMinutes: Int,
  val virtualPageCount: Int,
)

data class ExtractedMarkdownAnkiCard(
  val front: String,
  val back: String,
  val tags: List<String>,
  val isCloze: Boolean,
  val sourceSection: String,
)

/**
 * Pure Kotlin GFM Markdown parser, offline math formatter ($...$, $$...$$, \(...\), \[...\]),
 * syntax highlighter, GitHub alert renderer ([!NOTE], [!TIP], etc.), interactive task list engine,
 * and 1-tap Anki flashcard extractor for Android 6.0–16.
 */
object MarkdownEngine {

  private val CODE_KEYWORDS = setOf(
    "abstract", "as", "async", "await", "boolean", "break", "case", "catch", "class", "const",
    "continue", "data", "def", "default", "delete", "do", "elif", "else", "enum", "export",
    "extends", "false", "final", "finally", "fn", "for", "from", "fun", "function", "if",
    "implements", "import", "in", "inline", "interface", "internal", "is", "let", "match",
    "mut", "namespace", "new", "none", "null", "object", "open", "override", "package",
    "private", "protected", "pub", "public", "raise", "readonly", "return", "sealed", "select",
    "self", "static", "struct", "super", "suspend", "switch", "then", "this", "throw", "true",
    "try", "type", "typeof", "undefined", "use", "val", "var", "void", "when", "where", "while",
    "with", "yield", "SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "DELETE", "JOIN",
    "LEFT", "INNER", "GROUP", "BY", "ORDER", "LIMIT", "CREATE", "TABLE", "AND", "OR", "NOT",
  )

  private val ALERT_META = mapOf(
    "NOTE" to ("Nota" to "md-alert-note"),
    "TIP" to ("Consejo" to "md-alert-tip"),
    "IMPORTANT" to ("Importante" to "md-alert-important"),
    "WARNING" to ("Atención" to "md-alert-warning"),
    "CAUTION" to ("Precaución" to "md-alert-caution"),
  )

  private val TOKEN_REGEX = Regex(
    """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)|\b(0x[0-9a-fA-F]+|\d+(?:\.\d+)?)\b|\b([A-Za-z_][A-Za-z0-9_]*)\b""",
  )

  fun isMarkdownFileName(nameOrUri: String?): Boolean {
    if (nameOrUri.isNullOrBlank()) return false
    val clean = nameOrUri.substringBefore('?').substringBefore('#').trim().lowercase()
    return clean.endsWith(".md") || clean.endsWith(".markdown") || clean.endsWith(".mdown")
  }

  fun escapeHtml(raw: String): String =
    raw.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")

  fun slugifyHeading(text: String, index: Int): String {
    val norm = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
      .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
      .replace(Regex("[^a-z0-9]+"), "-")
      .trim('-')
      .take(48)
    return if (norm.isNotEmpty()) "md-h-$index-$norm" else "md-h-$index"
  }

  fun extractFrontmatter(rawMarkdown: String): Pair<MarkdownFrontmatter, String> {
    val normalized = rawMarkdown.removePrefix("\uFEFF").replace("\r\n", "\n")
    if (!normalized.startsWith("---\n")) {
      return MarkdownFrontmatter() to normalized
    }
    val endIdx = normalized.indexOf("\n---\n", startIndex = 4)
    val altEnd = if (endIdx < 0 && normalized.endsWith("\n---")) normalized.length - 4 else endIdx
    if (altEnd < 0 || altEnd > 4000) {
      return MarkdownFrontmatter() to normalized
    }

    var title: String? = null
    var author: String? = null
    var date: String? = null
    var tags: List<String> = emptyList()

    val block = normalized.substring(4, altEnd)
    for (line in block.split('\n')) {
      val colon = line.indexOf(':')
      if (colon <= 0) continue
      val key = line.substring(0, colon).trim().lowercase()
      val value = line.substring(colon + 1).trim().trim('"', '\'')
      if (value.isEmpty()) continue
      when (key) {
        "title", "titulo", "título" -> title = value
        "author", "autor" -> author = value
        "date", "fecha" -> date = value
        "tags", "etiquetas" -> {
          tags = value.trim('[', ']')
            .split(',', ';')
            .map { it.trim().trim('"', '\'') }
            .filter { it.isNotEmpty() }
        }
      }
    }
    val body = normalized.substring(altEnd + 4).trimStart('\n')
    return MarkdownFrontmatter(title, author, date, tags) to body
  }

  fun highlightCodeTokens(code: String, lang: String): String {
    val cleanLang = lang.trim().lowercase()
    if (cleanLang.isEmpty() || cleanLang == "text" || cleanLang == "txt" || cleanLang == "plaintext") {
      return escapeHtml(code)
    }
    val sb = StringBuilder(code.length + 128)
    var lastIdx = 0
    for (m in TOKEN_REGEX.findAll(code)) {
      if (m.range.first > lastIdx) {
        sb.append(escapeHtml(code.substring(lastIdx, m.range.first)))
      }
      val comment = m.groups[1]?.value
      val str = m.groups[2]?.value
      val num = m.groups[3]?.value
      val ident = m.groups[4]?.value
      when {
        comment != null -> sb.append("""<span class="md-tok-comment">${escapeHtml(comment)}</span>""")
        str != null -> sb.append("""<span class="md-tok-string">${escapeHtml(str)}</span>""")
        num != null -> sb.append("""<span class="md-tok-number">${escapeHtml(num)}</span>""")
        ident != null -> {
          when {
            ident in CODE_KEYWORDS -> sb.append("""<span class="md-tok-keyword">${escapeHtml(ident)}</span>""")
            ident.first().isUpperCase() -> sb.append("""<span class="md-tok-type">${escapeHtml(ident)}</span>""")
            else -> sb.append(escapeHtml(ident))
          }
        }
        else -> sb.append(escapeHtml(m.value))
      }
      lastIdx = m.range.last + 1
    }
    if (lastIdx < code.length) {
      sb.append(escapeHtml(code.substring(lastIdx)))
    }
    return sb.toString()
  }

  private fun formatMathExpression(rawTex: String, block: Boolean): String {
    var s = rawTex.trim()
    if (s.isEmpty()) return ""
    s = escapeHtml(s)

    val symbols = listOf(
      "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\delta" to "δ", "\\Delta" to "Δ",
      "\\epsilon" to "ε", "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ", "\\pi" to "π",
      "\\sigma" to "σ", "\\Sigma" to "Σ", "\\omega" to "ω", "\\Omega" to "Ω", "\\phi" to "φ",
      "\\infty" to "∞", "\\pm" to "±", "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
      "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥", "\\ge" to "≥", "\\neq" to "≠", "\\ne" to "≠",
      "\\approx" to "≈", "\\rightarrow" to "→", "\\to" to "→", "\\leftarrow" to "←",
      "\\Rightarrow" to "⇒", "\\Leftrightarrow" to "⇔", "\\sum" to "∑", "\\int" to "∫",
      "\\partial" to "∂", "\\nabla" to "∇", "\\degree" to "°",
    )
    for ((k, v) in symbols) {
      s = s.replace(k, v)
    }

    repeat(3) {
      s = Regex("""\\(?:text|mathrm|mathbf|mathit)\{([^{}]+)\}""").replace(s) { it.groupValues[1] }
      s = Regex("""\\sqrt\{([^{}]+)\}""").replace(s) { "√(${it.groupValues[1]})" }
      s = Regex("""\^\{([^{}]+)\}""").replace(s) { "<sup>${it.groupValues[1]}</sup>" }
      s = Regex("""_\{([^{}]+)\}""").replace(s) { "<sub>${it.groupValues[1]}</sub>" }
      s = Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}""").replace(s) { m ->
        """<span class="md-frac"><span class="num">${m.groupValues[1]}</span><span class="den">${m.groupValues[2]}</span></span>"""
      }
    }
    s = Regex("""\^([A-Za-z0-9+-])""").replace(s) { "<sup>${it.groupValues[1]}</sup>" }
    s = Regex("""_([A-Za-z0-9+-])""").replace(s) { "<sub>${it.groupValues[1]}</sub>" }

    return if (block) {
      """<div class="md-math-display">$s</div>"""
    } else {
      """<span class="md-math-inline">$s</span>"""
    }
  }

  private fun sanitizeHref(rawUrl: String): String? {
    val u = rawUrl.trim()
    if (u.isEmpty()) return null
    if (u.startsWith("#")) return u
    val lower = u.lowercase()
    if (lower.startsWith("javascript:") ||
      lower.startsWith("vbscript:") ||
      lower.startsWith("file:") ||
      lower.startsWith("content:") ||
      lower.startsWith("data:text/html")
    ) {
      return null
    }
    return u
  }

  private fun renderInline(text: String): String {
    val placeholders = mutableListOf<String>()
    fun stash(html: String): String {
      val token = "\u0000MDPH_${placeholders.size}\u0000"
      placeholders.add(html)
      return token
    }

    // 1. Inline code spans
    var s = Regex("""(`+)([^`]|[^`][\s\S]*?[^`])\1(?!`)""").replace(text) { m ->
      stash("""<code class="md-inline-code">${escapeHtml(m.groupValues[2].trim())}</code>""")
    }

    // 2. Math spans
    s = Regex("""\$\$([\s\S]+?)\$\$""").replace(s) { stash(formatMathExpression(it.groupValues[1], true)) }
    s = Regex("""\\\[([\s\S]+?)\\\]""").replace(s) { stash(formatMathExpression(it.groupValues[1], true)) }
    s = Regex("""\\\(([\s\S]+?)\\\)""").replace(s) { stash(formatMathExpression(it.groupValues[1], false)) }
    s = s.replace("\\$", stash("$"))
    s = Regex("""(^|[^$\\])\$(?!\s)([^$\n]+?)(?<!\s)\$(?!\d)""").replace(s) { m ->
      val pre = m.groupValues[1]
      val tex = m.groupValues[2]
      if (Regex("""^\d+(?:[.,]\d+)?$""").matches(tex.trim())) {
        "$pre$$tex$"
      } else {
        "$pre${stash(formatMathExpression(tex, false))}"
      }
    }

    // 3. Escape raw HTML to block any XSS
    s = escapeHtml(s)

    // 4. Images & Links
    s = Regex("""!\[([^\]]*)]\(([^)\s]+)(?:\s+&quot;([^&]*)&quot;)?\)""").replace(s) { m ->
      val safe = sanitizeHref(m.groupValues[2]) ?: return@replace ""
      stash("""<img class="md-img" src="$safe" alt="${m.groupValues[1]}" />""")
    }
    s = Regex("""\[([^\]]+)]\(([^)\s]+)(?:\s+&quot;([^&]*)&quot;)?\)""").replace(s) { m ->
      val label = m.groupValues[1]
      val safe = sanitizeHref(m.groupValues[2]) ?: return@replace label
      stash("""<a class="md-link" href="$safe">$label</a>""")
    }
    s = Regex("""(^|[\s(])(https?://[^\s<)]+)""").replace(s) { m ->
      val pre = m.groupValues[1]
      val url = m.groupValues[2]
      "$pre${stash("""<a class="md-link" href="$url">$url</a>""")}"
    }

    // 5. Cloze pills & inline styling
    s = Regex("""\{\{c\d+::([\s\S]*?)(?:::([\s\S]*?))?\}\}""", RegexOption.IGNORE_CASE).replace(s) { m ->
      val ans = m.groupValues[1]
      val hint = m.groupValues[2].trim()
      val label = if (hint.isNotEmpty()) "[$hint]" else ans
      """<mark class="md-cloze-pill">$label</mark>"""
    }
    s = Regex("""==([^=\n]+)===""").replace(s) { "<mark class=\"md-highlight\">${it.groupValues[1]}</mark>" }
    s = Regex("""==([^=\n]+)==""").replace(s) { "<mark class=\"md-highlight\">${it.groupValues[1]}</mark>" }
    s = Regex("""\*\*\*([^*\n]+)\*\*\*""").replace(s) { "<strong><em>${it.groupValues[1]}</em></strong>" }
    s = Regex("""\*\*([^*\n]+)\*\*""").replace(s) { "<strong>${it.groupValues[1]}</strong>" }
    s = Regex("""__([^_\n]+)__""").replace(s) { "<strong>${it.groupValues[1]}</strong>" }
    s = Regex("""(^|[^*])\*([^*\n]+)\*(?!\*)""").replace(s) { "${it.groupValues[1]}<em>${it.groupValues[2]}</em>" }
    s = Regex("""(^|[^A-Za-z0-9_])_([^_\n]+)_(?![A-Za-z0-9_])""").replace(s) { "${it.groupValues[1]}<em>${it.groupValues[2]}</em>" }
    s = Regex("""~~([^~\n]+)~~""").replace(s) { "<del>${it.groupValues[1]}</del>" }

    repeat(2) {
      s = Regex("""\u0000MDPH_(\d+)\u0000""").replace(s) { m ->
        placeholders.getOrNull(m.groupValues[1].toIntOrNull() ?: -1).orEmpty()
      }
    }
    return s
  }

  private fun splitTableCells(line: String): List<String> {
    var trimmed = line.trim()
    if (trimmed.startsWith("|")) trimmed = trimmed.drop(1)
    if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) trimmed = trimmed.dropLast(1)
    val cells = mutableListOf<String>()
    val cur = StringBuilder()
    var i = 0
    while (i < trimmed.length) {
      if (trimmed[i] == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
        cur.append('|')
        i += 2
      } else if (trimmed[i] == '|') {
        cells.add(cur.toString().trim())
        cur.clear()
        i++
      } else {
        cur.append(trimmed[i])
        i++
      }
    }
    cells.add(cur.toString().trim())
    return cells
  }

  private fun isTableSeparatorLine(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('|') && !trimmed.contains('-')) return false
    val cells = splitTableCells(trimmed)
    return cells.isNotEmpty() && cells.all { Regex("""^:?-{3,}:?$""").matches(it) }
  }

  fun stripMarkdownToPlainText(md: String): String {
    return md
      .replace(Regex("""```[\s\S]*?```""")) { it.value.replace(Regex("""```\w*\n?"""), " ") }
      .replace(Regex("""\$\$([\s\S]+?)\$\$"""), " $1 ")
      .replace(Regex("""\{\{c\d+::([\s\S]*?)(?:::[\s\S]*?)?\}\}""", RegexOption.IGNORE_CASE), "$1")
      .replace(Regex("""!\[([^\]]*)]\([^)]+\)"""), "$1")
      .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
      .replace(Regex("""^#{1,6}\s+""", RegexOption.MULTILINE), "")
      .replace(Regex("""^>\s*(\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)])?""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)), "")
      .replace(Regex("""[*_~`=]"""), "")
      .replace(Regex("""\s+"""), " ")
      .trim()
  }

  fun parse(rawMarkdown: String): ParsedMarkdownDoc {
    val (frontmatter, body) = extractFrontmatter(rawMarkdown)
    val lines = body.split('\n')
    val htmlParts = mutableListOf<String>()
    val headings = mutableListOf<MarkdownHeading>()
    val sectionsRaw = mutableListOf<String>()
    val currentSectionLines = mutableListOf<String>()
    var codeBlockIndex = 0

    fun pushCurrentSection() {
      val plain = stripMarkdownToPlainText(currentSectionLines.joinToString("\n"))
      if (plain.isNotEmpty()) sectionsRaw.add(plain)
      currentSectionLines.clear()
    }

    var i = 0
    while (i < lines.size) {
      val line = lines[i]
      val trimmed = line.trim()
      if (trimmed.isEmpty()) {
        i++
        continue
      }

      // 1. Fenced code block
      val fenceMatch = Regex("""^(`{3,}|~{3,})\s*([^\s`~]*)""").find(trimmed)
      if (fenceMatch != null) {
        val fence = fenceMatch.groupValues[1]
        val lang = fenceMatch.groupValues[2]
        val codeLines = mutableListOf<String>()
        i++
        while (i < lines.size && !lines[i].trim().startsWith(fence)) {
          codeLines.add(lines[i])
          i++
        }
        if (i < lines.size) i++
        val rawCode = codeLines.joinToString("\n")
        currentSectionLines.add(rawCode)
        val highlighted = highlightCodeTokens(rawCode, lang)
        val langBadge = escapeHtml(lang.ifEmpty { "código" })
        val blockId = "md-code-${codeBlockIndex++}"
        htmlParts.add(
          """<div class="md-code-card"><div class="md-code-header"><span class="md-code-lang">$langBadge</span>""" +
            """<button type="button" class="md-copy-btn" data-copy-id="$blockId">Copiar</button></div>""" +
            """<pre class="md-pre"><code id="$blockId">$highlighted</code></pre></div>""",
        )
        continue
      }

      // 2. Display Math block ($$ ... $$)
      if (trimmed.startsWith("$$")) {
        if (trimmed.endsWith("$$") && trimmed.length > 4) {
          htmlParts.add(formatMathExpression(trimmed.substring(2, trimmed.length - 2), true))
          i++
          continue
        }
        val mathLines = mutableListOf(trimmed.drop(2))
        i++
        while (i < lines.size && !lines[i].trim().endsWith("$$")) {
          mathLines.add(lines[i])
          i++
        }
        if (i < lines.size) {
          mathLines.add(lines[i].trim().dropLast(2))
          i++
        }
        htmlParts.add(formatMathExpression(mathLines.joinToString("\n"), true))
        continue
      }

      // 3. ATX Heading
      val headingMatch = Regex("""^(#{1,6})\s+(.+?)\s*#*$""").find(trimmed)
      if (headingMatch != null) {
        pushCurrentSection()
        val level = headingMatch.groupValues[1].length
        val rawHeading = headingMatch.groupValues[2].trim()
        val plainHeading = stripMarkdownToPlainText(rawHeading)
        val idx = headings.size
        val id = slugifyHeading(plainHeading, idx)
        headings.add(MarkdownHeading(idx, level, plainHeading, id, i))
        currentSectionLines.add(plainHeading)
        htmlParts.add(
          """<h$level id="$id" data-sec="$idx" class="md-heading md-h$level">${renderInline(rawHeading)}</h$level>""",
        )
        i++
        continue
      }

      // 4. Horizontal Rule
      if (Regex("""^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$""").matches(trimmed)) {
        htmlParts.add("""<hr class="md-hr" />""")
        i++
        continue
      }

      // 5. GFM Table
      if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparatorLine(lines[i + 1])) {
        val headers = splitTableCells(lines[i])
        val aligns = splitTableCells(lines[i + 1]).map { sep ->
          val left = sep.startsWith(':')
          val right = sep.endsWith(':')
          when {
            left && right -> "center"
            right -> "right"
            else -> "left"
          }
        }
        currentSectionLines.add(headers.joinToString(" — "))
        i += 2
        val rows = mutableListOf<List<String>>()
        while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
          val cells = splitTableCells(lines[i])
          rows.add(cells)
          currentSectionLines.add(cells.joinToString(" "))
          i++
        }
        val ths = headers.mapIndexed { colIdx, h ->
          """<th style="text-align:${aligns.getOrElse(colIdx) { "left" }}">${renderInline(h)}</th>"""
        }.joinToString("")
        val trs = rows.joinToString("") { r ->
          val tds = headers.indices.joinToString("") { colIdx ->
            """<td style="text-align:${aligns.getOrElse(colIdx) { "left" }}">${renderInline(r.getOrElse(colIdx) { "" })}</td>"""
          }
          "<tr>$tds</tr>"
        }
        htmlParts.add("""<div class="md-table-wrap"><table class="md-table"><thead><tr>$ths</tr></thead><tbody>$trs</tbody></table></div>""")
        continue
      }

      // 6. Blockquote / GitHub Alert
      if (trimmed.startsWith(">")) {
        val qLines = mutableListOf<String>()
        while (i < lines.size && lines[i].trim().startsWith(">")) {
          qLines.add(lines[i].trim().replaceFirst(Regex("""^>\s?"""), ""))
          i++
        }
        currentSectionLines.addAll(qLines)
        val first = qLines.firstOrNull()?.trim().orEmpty()
        val alertMatch = Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\s*(.*)$""", RegexOption.IGNORE_CASE).find(first)
        if (alertMatch != null) {
          val key = alertMatch.groupValues[1].uppercase()
          val (defaultLabel, cls) = ALERT_META[key] ?: ("Nota" to "md-alert-note")
          val customTitle = alertMatch.groupValues[2].trim()
          val inner = qLines.drop(1).filter { it.isNotBlank() }.joinToString("") { "<p>${renderInline(it)}</p>" }
          htmlParts.add(
            """<div class="md-alert $cls"><div class="md-alert-title">${escapeHtml(customTitle.ifEmpty { defaultLabel })}</div><div class="md-alert-body">$inner</div></div>""",
          )
        } else {
          val inner = qLines.filter { it.isNotBlank() }.joinToString("") { "<p>${renderInline(it)}</p>" }
          htmlParts.add("""<blockquote class="md-blockquote">$inner</blockquote>""")
        }
        continue
      }

      // 7. Lists & Interactive Task Lists
      val listMatch = Regex("""^(\s*)([-*+]|\d+\.)\s+(.+)$""").find(line)
      if (listMatch != null) {
        val ordered = listMatch.groupValues[2].endsWith('.')
        val items = mutableListOf<String>()
        while (i < lines.size) {
          val m = Regex("""^(\s*)([-*+]|\d+\.)\s+(.+)$""").find(lines[i]) ?: break
          val itemBody = m.groupValues[3].trim()
          currentSectionLines.add(itemBody)
          val taskMatch = Regex("""^\[([ xX])]\s+(.+)$""").find(itemBody)
          if (taskMatch != null) {
            val checked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
            items.add(
              """<li class="md-task-item"><label class="md-task-label"><input type="checkbox"${if (checked) " checked" else ""} /><span>${renderInline(taskMatch.groupValues[2])}</span></label></li>""",
            )
          } else {
            items.add("<li>${renderInline(itemBody)}</li>")
          }
          i++
        }
        val tag = if (ordered) "ol" else "ul"
        htmlParts.add("""<$tag class="md-list">${items.joinToString("")}</$tag>""")
        continue
      }

      // 8. Paragraph
      val para = mutableListOf<String>()
      while (i < lines.size) {
        val cur = lines[i]
        val ct = cur.trim()
        if (ct.isEmpty() ||
          Regex("""^(`{3,}|~{3,})""").containsMatchIn(ct) ||
          ct.startsWith("$$") ||
          Regex("""^#{1,6}\s+""").containsMatchIn(ct) ||
          ct.startsWith(">") ||
          Regex("""^(\s*)([-*+]|\d+\.)\s+""").containsMatchIn(cur) ||
          Regex("""^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$""").matches(ct) ||
          (ct.contains('|') && i + 1 < lines.size && isTableSeparatorLine(lines[i + 1]))
        ) {
          break
        }
        para.add(ct)
        i++
      }
      if (para.isNotEmpty()) {
        currentSectionLines.addAll(para)
        htmlParts.add("""<p class="md-p">${para.joinToString("<br />") { renderInline(it) }}</p>""")
      } else {
        i++
      }
    }

    pushCurrentSection()

    val plainText = sectionsRaw.joinToString("\n\n").trim()
    val wordCount = if (plainText.isEmpty()) 0 else plainText.split(Regex("""\s+""")).count { it.isNotBlank() }
    val readMin = max(1, (wordCount / 210.0).roundToInt())
    val virtualPages = max(1, if (headings.isNotEmpty()) headings.size else ceil(wordCount / 260.0).toInt())

    return ParsedMarkdownDoc(
      htmlBody = htmlParts.joinToString("\n"),
      headings = headings,
      frontmatter = frontmatter,
      plainText = plainText,
      sectionsPlainText = if (sectionsRaw.isNotEmpty()) sectionsRaw else listOf(plainText.ifEmpty { "Documento Markdown vacío." }),
      wordCount = wordCount,
      estimatedReadMinutes = readMin,
      virtualPageCount = virtualPages,
    )
  }

  private data class MdThemeColors(
    val bg: String,
    val fg: String,
    val muted: String,
    val border: String,
    val codeBg: String,
    val accent: String,
  )

  /**
   * Builds a complete, self-contained HTML document for the Android Compose WebView reader.
   */
  fun buildWebViewDocument(
    parsed: ParsedMarkdownDoc,
    theme: ReadingTheme,
    fontSizePx: Int,
  ): String {
    val (bg, fg, muted, border, codeBg, accent) = when (theme) {
      ReadingTheme.NORMAL -> MdThemeColors("#FFFFFF", "#18202C", "#5A6578", "#E2E7F0", "#F3F6FB", "#2554B0")
      ReadingTheme.SEPIA -> MdThemeColors("#F6EEDB", "#2C2216", "#6E5A42", "#DFD1B4", "#ECE1C8", "#8F5100")
      ReadingTheme.NIGHT -> MdThemeColors("#111622", "#E8EDF7", "#98A6C0", "#273248", "#0A0E16", "#82ABFF")
      ReadingTheme.LOW_CONTRAST -> MdThemeColors("#E9EDF2", "#232B36", "#596575", "#CFD7E2", "#DDE3EC", "#2B579A")
    }
    val strColor = if (theme == ReadingTheme.NIGHT) "#80E0A7" else "#2E8B57"

    val fmHtml = buildString {
      val fm = parsed.frontmatter
      if (!fm.title.isNullOrBlank() || !fm.author.isNullOrBlank() || !fm.date.isNullOrBlank() || fm.tags.isNotEmpty()) {
        append("""<div class="md-fm">""")
        if (!fm.title.isNullOrBlank()) append("<strong>${escapeHtml(fm.title)}</strong> ")
        if (!fm.author.isNullOrBlank()) append("<span>• ${escapeHtml(fm.author)}</span> ")
        if (!fm.date.isNullOrBlank()) append("<span>• ${escapeHtml(fm.date)}</span> ")
        for (t in fm.tags) append("""<span class="md-tag">#${escapeHtml(t)}</span> """)
        append("</div>")
      }
    }

    return """
      <!doctype html>
      <html>
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0" />
        <style>
          * { box-sizing: border-box; }
          html, body {
            margin: 0;
            padding: 18px 16px 68px;
            background: $bg;
            color: $fg;
            font-family: -apple-system, Roboto, "Segoe UI", sans-serif;
            font-size: ${fontSizePx}px;
            line-height: 1.72;
            word-break: break-word;
          }
          .md-container { max-width: 780px; margin: 0 auto; }
          .md-fm { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; padding-bottom: 12px; margin-bottom: 16px; border-bottom: 1px solid $border; font-size: 0.82em; color: $muted; }
          .md-tag { padding: 2px 8px; border-radius: 999px; background: rgba(125,166,255,0.18); color: $accent; font-weight: 700; }
          .md-heading { line-height: 1.3; margin: 1.4em 0 0.5em; font-weight: 800; }
          .md-h1 { font-size: 1.72em; padding-bottom: 0.28em; border-bottom: 1px solid $border; }
          .md-h2 { font-size: 1.4em; padding-bottom: 0.2em; border-bottom: 1px solid $border; }
          .md-h3 { font-size: 1.18em; }
          .md-p { margin: 0.76em 0; }
          .md-list { margin: 0.72em 0; padding-left: 1.45em; }
          .md-list li { margin: 0.34em 0; }
          .md-task-item { list-style: none; margin-left: -1.2em; }
          .md-task-label { display: inline-flex; align-items: baseline; gap: 8px; }
          .md-task-label input { width: 16px; height: 16px; accent-color: $accent; transform: translateY(2px); }
          .md-inline-code { font-family: monospace; font-size: 0.88em; padding: 2px 6px; border-radius: 6px; background: $codeBg; border: 1px solid $border; }
          .md-code-card { margin: 1em 0; border-radius: 12px; overflow: hidden; border: 1px solid $border; background: $codeBg; }
          .md-code-header { display: flex; justify-content: space-between; align-items: center; padding: 6px 12px; border-bottom: 1px solid $border; font-size: 0.74em; color: $muted; }
          .md-code-lang { font-weight: 800; text-transform: uppercase; }
          .md-copy-btn { border: 1px solid $border; background: transparent; color: inherit; border-radius: 7px; padding: 3px 10px; font-size: 1em; font-weight: 700; }
          .md-pre { margin: 0; padding: 12px 14px; overflow-x: auto; font-family: monospace; font-size: 0.85em; line-height: 1.52; }
          .md-tok-keyword { color: #C678DD; font-weight: 600; }
          .md-tok-string { color: $strColor; }
          .md-tok-comment { color: $muted; font-style: italic; }
          .md-tok-number { color: #D97706; }
          .md-tok-type { color: #3B82F6; }
          .md-table-wrap { margin: 1em 0; overflow-x: auto; border-radius: 10px; border: 1px solid $border; }
          .md-table { width: 100%; border-collapse: collapse; font-size: 0.9em; }
          .md-table th, .md-table td { padding: 8px 11px; border-bottom: 1px solid $border; border-right: 1px solid $border; }
          .md-table th:last-child, .md-table td:last-child { border-right: none; }
          .md-table tr:last-child td { border-bottom: none; }
          .md-table thead th { background: $codeBg; font-weight: 700; }
          .md-blockquote { margin: 1em 0; padding: 8px 14px; border-left: 4px solid $accent; background: $codeBg; border-radius: 0 10px 10px 0; color: $muted; }
          .md-alert { margin: 1em 0; padding: 11px 14px; border-radius: 12px; border-left: 4px solid $accent; background: $codeBg; }
          .md-alert-title { font-weight: 800; font-size: 0.92em; margin-bottom: 4px; }
          .md-alert-note { border-left-color: #3B82F6; } .md-alert-note .md-alert-title { color: #3B82F6; }
          .md-alert-tip { border-left-color: #10B981; } .md-alert-tip .md-alert-title { color: #10B981; }
          .md-alert-important { border-left-color: #8B5CF6; } .md-alert-important .md-alert-title { color: #8B5CF6; }
          .md-alert-warning { border-left-color: #F59E0B; } .md-alert-warning .md-alert-title { color: #D97706; }
          .md-alert-caution { border-left-color: #EF4444; } .md-alert-caution .md-alert-title { color: #EF4444; }
          .md-hr { border: none; border-top: 1px solid $border; margin: 1.6em 0; }
          .md-link { color: $accent; text-decoration: underline; }
          .md-img { max-width: 100%; height: auto; border-radius: 10px; }
          .md-highlight { background: rgba(255,224,71,0.45); color: inherit; padding: 1px 4px; border-radius: 4px; }
          .md-cloze-pill { background: rgba(125,166,255,0.22); color: $accent; border: 1px dashed rgba(125,166,255,0.65); padding: 1px 7px; border-radius: 6px; font-weight: 700; }
          .md-math-display { margin: 1em 0; text-align: center; font-family: Georgia, serif; font-size: 1.12em; overflow-x: auto; }
          .md-math-inline { font-family: Georgia, serif; }
          .md-frac { display: inline-flex; flex-direction: column; align-items: center; vertical-align: middle; margin: 0 3px; font-size: 0.86em; }
          .md-frac .num { border-bottom: 1px solid currentColor; padding: 0 3px; }
          .md-frac .den { padding: 0 3px; }
        </style>
        <script>
          function lumenScrollToSection(idx) {
            var el = document.querySelector('[data-sec="' + idx + '"]');
            if (el) { el.scrollIntoView({ behavior: 'smooth', block: 'start' }); return; }
            var total = ${parsed.virtualPageCount};
            if (total > 1) {
              var frac = idx / (total - 1);
              window.scrollTo({ top: frac * Math.max(0, document.body.scrollHeight - window.innerHeight), behavior: 'smooth' });
            }
          }
          function lumenSetFontSize(px) {
            document.body.style.fontSize = px + 'px';
          }
          document.addEventListener('click', function(ev) {
            var t = ev.target;
            if (!t || !t.closest) return;
            var btn = t.closest('.md-copy-btn');
            if (btn) {
              var cid = btn.getAttribute('data-copy-id');
              var codeEl = cid ? document.getElementById(cid) : null;
              if (codeEl && window.LumenMarkdownBridge && window.LumenMarkdownBridge.copyCode) {
                window.LumenMarkdownBridge.copyCode(codeEl.textContent || '');
                btn.textContent = '¡Copiado!';
                setTimeout(function() { btn.textContent = 'Copiar'; }, 1300);
              }
              return;
            }
            var a = t.closest('a.md-link');
            if (a) {
              var href = a.getAttribute('href') || '';
              if (href.indexOf('#') === 0) {
                ev.preventDefault();
                var target = document.getElementById(href.substring(1));
                if (target) target.scrollIntoView({ behavior: 'smooth' });
              } else if (window.LumenMarkdownBridge && window.LumenMarkdownBridge.openExternal) {
                ev.preventDefault();
                window.LumenMarkdownBridge.openExternal(href);
              }
            }
          });
          var lastSec = -1;
          window.addEventListener('scroll', function() {
            var hs = document.querySelectorAll('[data-sec]');
            var sec = 0;
            if (hs.length > 0) {
              for (var i = 0; i < hs.length; i++) {
                if (hs[i].getBoundingClientRect().top <= 110) sec = i;
              }
            } else {
              var total = ${parsed.virtualPageCount};
              var maxS = Math.max(1, document.body.scrollHeight - window.innerHeight);
              sec = Math.min(total - 1, Math.floor((window.scrollY / maxS) * total));
            }
            if (sec !== lastSec) {
              lastSec = sec;
              if (window.LumenMarkdownBridge && window.LumenMarkdownBridge.onSectionChanged) {
                window.LumenMarkdownBridge.onSectionChanged(sec);
              }
            }
          }, { passive: true });
        </script>
      </head>
      <body>
        <div class="md-container">
          $fmHtml
          ${parsed.htmlBody}
        </div>
      </body>
      </html>
    """.trimIndent()
  }

  /**
   * 1-Tap Markdown -> Anki Studio flashcard extractor (Cloze, `::`, Q:/A:, 2-col tables, and `##` headings).
   */
  fun extractAnkiCards(rawMarkdown: String, docTitle: String): List<ExtractedMarkdownAnkiCard> {
    val (frontmatter, body) = extractFrontmatter(rawMarkdown)
    val baseTags = listOf("markdown") + frontmatter.tags.map { it.replace(Regex("\\s+"), "_") }
    val cards = mutableListOf<ExtractedMarkdownAnkiCard>()
    val seen = HashSet<String>()

    fun addCard(c: ExtractedMarkdownAnkiCard) {
      val f = c.front.trim()
      val b = c.back.trim()
      if (f.isEmpty() || (!c.isCloze && b.isEmpty())) return
      val key = "${if (c.isCloze) "C" else "B"}:${f.lowercase()}"
      if (seen.add(key)) {
        cards.add(c.copy(front = f, back = b))
      }
    }

    val lines = body.split('\n')
    var currentH1 = docTitle
    var activeHeadingLevel = 0
    var activeHeadingText: String? = null
    val activeHeadingLines = mutableListOf<String>()
    var inFence = false

    fun flushHeading() {
      val hText = activeHeadingText?.trim().orEmpty()
      if (activeHeadingLevel >= 2 && hText.length >= 3) {
        val plainBody = stripMarkdownToPlainText(activeHeadingLines.joinToString("\n"))
        if (plainBody.length in 10..900) {
          val prefix = if (currentH1.isNotBlank() && currentH1 != hText) "<small>${escapeHtml(currentH1)}</small><br>" else ""
          val bulletHtml = activeHeadingLines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(8)
            .joinToString("<br>") { escapeHtml(it.replaceFirst(Regex("""^[-*+]\s+"""), "• ")) }
          addCard(
            ExtractedMarkdownAnkiCard(
              front = "$prefix${escapeHtml(hText)}",
              back = bulletHtml,
              tags = baseTags,
              isCloze = false,
              sourceSection = hText,
            ),
          )
        }
      }
      activeHeadingText = null
      activeHeadingLines.clear()
    }

    var i = 0
    while (i < lines.size) {
      val trimmed = lines[i].trim()
      if (Regex("""^(`{3,}|~{3,})""").containsMatchIn(trimmed)) {
        inFence = !inFence
        i++
        continue
      }
      if (inFence || trimmed.isEmpty()) {
        i++
        continue
      }

      val hMatch = Regex("""^(#{1,6})\s+(.+?)\s*#*$""").find(trimmed)
      if (hMatch != null) {
        flushHeading()
        val lvl = hMatch.groupValues[1].length
        val text = stripMarkdownToPlainText(hMatch.groupValues[2])
        if (lvl == 1) {
          currentH1 = text
        } else {
          activeHeadingLevel = lvl
          activeHeadingText = text
        }
        i++
        continue
      }

      if (Regex("""\{\{c\d+::""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
        addCard(
          ExtractedMarkdownAnkiCard(
            front = trimmed.replaceFirst(Regex("""^[-*+]\s+"""), ""),
            back = activeHeadingText ?: currentH1,
            tags = baseTags + "cloze",
            isCloze = true,
            sourceSection = activeHeadingText ?: currentH1,
          ),
        )
        i++
        continue
      }

      val sepIdx = trimmed.indexOf(" :: ")
      if (sepIdx > 1) {
        val left = stripMarkdownToPlainText(trimmed.substring(0, sepIdx).replaceFirst(Regex("""^[-*+]\s+"""), ""))
        val right = stripMarkdownToPlainText(trimmed.substring(sepIdx + 4))
        if (left.isNotEmpty() && right.isNotEmpty()) {
          addCard(
            ExtractedMarkdownAnkiCard(
              front = escapeHtml(left),
              back = escapeHtml(right),
              tags = baseTags,
              isCloze = false,
              sourceSection = activeHeadingText ?: currentH1,
            ),
          )
          i++
          continue
        }
      }

      val qaMatch = Regex("""^(?:Q|P|Pregunta)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE).find(trimmed)
      if (qaMatch != null && i + 1 < lines.size) {
        val ansMatch = Regex("""^(?:A|R|Respuesta)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE).find(lines[i + 1].trim())
        if (ansMatch != null) {
          addCard(
            ExtractedMarkdownAnkiCard(
              front = escapeHtml(stripMarkdownToPlainText(qaMatch.groupValues[1])),
              back = escapeHtml(stripMarkdownToPlainText(ansMatch.groupValues[1])),
              tags = baseTags,
              isCloze = false,
              sourceSection = activeHeadingText ?: currentH1,
            ),
          )
          i += 2
          continue
        }
      }

      if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparatorLine(lines[i + 1])) {
        val headers = splitTableCells(trimmed)
        i += 2
        while (i < lines.size && lines[i].trim().contains('|')) {
          val cells = splitTableCells(lines[i])
          if (headers.size >= 2 && cells.size >= 2) {
            val term = stripMarkdownToPlainText(cells[0])
            val def = stripMarkdownToPlainText(cells.drop(1).joinToString(" — "))
            if (term.isNotEmpty() && def.isNotEmpty()) {
              addCard(
                ExtractedMarkdownAnkiCard(
                  front = "<small>${escapeHtml(activeHeadingText ?: headers[0])}</small><br>${escapeHtml(term)}",
                  back = escapeHtml(def),
                  tags = baseTags + "tabla",
                  isCloze = false,
                  sourceSection = activeHeadingText ?: currentH1,
                ),
              )
            }
          }
          i++
        }
        continue
      }

      if (activeHeadingText != null) {
        activeHeadingLines.add(trimmed)
      }
      i++
    }
    flushHeading()
    return cards
  }
}
