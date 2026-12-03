package com.lumenpdf.reader.anki

import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.max

data class RenderedAnkiAudio(
  val filename: String,
  val url: String,
)

data class RenderedAnkiCard(
  val frontHtml: String,
  val backHtml: String,
  val frontAudios: List<RenderedAnkiAudio>,
  val backAudios: List<RenderedAnkiAudio>,
  val expectedTypeAnswer: String?,
  val plainFrontPreview: String,
  val plainBackPreview: String,
  val scopedCss: String,
)

enum class DiffSegmentStatus { MATCH, EXTRA, MISSING }

data class TypedDiffSegment(
  val text: String,
  val status: DiffSegmentStatus,
)

data class TypedDiffResult(
  val segments: List<TypedDiffSegment>,
  val exactMatch: Boolean,
  val similarityPercent: Int,
)

/**
 * Pure Kotlin Anki template renderer (supports conditionals, FrontSide, interactive Cloze,
 * `{{type:...}}` diff, `{{hint:...}}`, furigana, `[sound:...]`, offline math formatting,
 * and `https://lumen-anki.local/media/<importId>/<filename>` disk streaming URLs).
 */
object AnkiTemplateEngine {

  const val MEDIA_HOST = "lumen-anki.local"

  private val SOUND_REGEX = Regex("""\[sound:([^\]]+)]""", RegexOption.IGNORE_CASE)
  private val CLOZE_OPEN_REGEX = Regex("""\{\{c(\d+)::""", RegexOption.IGNORE_CASE)
  private val CONDITIONAL_REGEX = Regex("""\{\{([#^])([^{}#/^]+?)\}\}([\s\S]*?)\{\{/\2\}\}""")
  private val PLACEHOLDER_REGEX = Regex("""\{\{([^{}]+)\}\}""")
  private val FURIGANA_REGEX = Regex("""([^\s<>\[\]]+)\[([^\]]+)]""")
  private val ATTR_URL_REGEX = Regex("""(\b(?:src|href|xlink:href)\s*=\s*)(["'])([^"']+)\2""", RegexOption.IGNORE_CASE)
  private val CSS_URL_REGEX = Regex("""url\(\s*(['"]?)([^)'"]+)\1\s*\)""", RegexOption.IGNORE_CASE)
  private val HR_ANSWER_REGEX = Regex("""<hr[^>]*id=["']?answer["']?[^>]*>""", RegexOption.IGNORE_CASE)

  private fun decodePercentOnceSafe(raw: String): String {
    if (!raw.contains('%')) return raw
    // Preserve '+' literally while decoding valid %XX sequences
    return runCatching {
      URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(raw)
  }

  private fun normalizeMediaFilename(raw: String): String {
    val unescaped = raw
      .replace("&amp;", "&", ignoreCase = true)
      .replace("&quot;", "\"", ignoreCase = true)
      .replace("&#39;", "'", ignoreCase = true)
      .trim()
      .trimStart('/')
    return decodePercentOnceSafe(unescaped)
  }

  fun buildMediaUrl(importId: String, filename: String): String {
    val encImp = URLEncoder.encode(importId.trim(), "UTF-8").replace("+", "%20")
    val cleanFile = normalizeMediaFilename(filename)
    val encFile = cleanFile
      .split('/')
      .filter { it.isNotEmpty() }
      .joinToString("/") { seg ->
        URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
      }
    return "https://$MEDIA_HOST/media/$encImp/$encFile"
  }

  private data class ClozeSpan(
    val start: Int,
    val endExclusive: Int,
    val num: Int,
    val answer: String,
    val hint: String,
  )

  /**
   * Balanced-brace scanner for `{{cN::answer::hint}}` so nested braces inside LaTeX/MathJax
   * (e.g. `{{c1::\frac{1}{\sqrt{2}}}}`) never truncate prematurely!
   */
  private fun scanClozeSpans(raw: String): List<ClozeSpan> {
    val spans = mutableListOf<ClozeSpan>()
    var searchIdx = 0
    while (searchIdx < raw.length) {
      val m = CLOZE_OPEN_REGEX.find(raw, searchIdx) ?: break
      val num = m.groupValues[1].toIntOrNull() ?: 0
      val bodyStart = m.range.last + 1
      var i = bodyStart
      var braceDepth = 0
      var splitColonsAt = -1
      var closeAt = -1
      while (i < raw.length) {
        val ch = raw[i]
        if (ch == '{') {
          braceDepth++
          i++
        } else if (ch == '}') {
          if (braceDepth == 0 && i + 1 < raw.length && raw[i + 1] == '}') {
            closeAt = i
            break
          }
          if (braceDepth > 0) braceDepth--
          i++
        } else if (ch == ':' && braceDepth == 0 && splitColonsAt < 0 && i + 1 < raw.length && raw[i + 1] == ':') {
          splitColonsAt = i
          i += 2
        } else {
          i++
        }
      }
      if (closeAt >= 0) {
        val ans = if (splitColonsAt >= 0) raw.substring(bodyStart, splitColonsAt) else raw.substring(bodyStart, closeAt)
        val hint = if (splitColonsAt >= 0) raw.substring(splitColonsAt + 2, closeAt) else ""
        spans.add(ClozeSpan(m.range.first, closeAt + 2, num, ans, hint))
        searchIdx = closeAt + 2
      } else {
        searchIdx = bodyStart
      }
    }
    return spans
  }

  fun extractClozeNumbers(raw: String): List<Int> {
    return scanClozeSpans(raw).map { it.num }.filter { it > 0 }.distinct().sorted()
  }

  fun extractClozeTargetText(raw: String, targetNum: Int): String {
    val matches = scanClozeSpans(raw).filter { it.num == targetNum }.map { stripHtmlToText(it.answer) }.filter { it.isNotEmpty() }
    return matches.joinToString(" · ")
  }

  private fun unwrapAllClozeToAnswer(raw: String): String {
    val spans = scanClozeSpans(raw)
    if (spans.isEmpty()) return raw
    val sb = StringBuilder(raw.length)
    var cursor = 0
    for (sp in spans) {
      sb.append(raw, cursor, sp.start)
      sb.append(sp.answer)
      cursor = sp.endExclusive
    }
    sb.append(raw, cursor, raw.length)
    return sb.toString()
  }

  fun stripHtmlToText(html: String): String {
    val unwrapped = unwrapAllClozeToAnswer(html)
    return unwrapped
      .replace(SOUND_REGEX, "")
      .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""</p>|</div>|</li>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<[^>]+>"""), "")
      .replace("&nbsp;", " ", ignoreCase = true)
      .replace("&amp;", "&", ignoreCase = true)
      .replace("&lt;", "<", ignoreCase = true)
      .replace("&gt;", ">", ignoreCase = true)
      .replace("&quot;", "\"", ignoreCase = true)
      .replace("&#39;", "'", ignoreCase = true)
      .replace(Regex("""\s+"""), " ")
      .trim()
  }

  private fun escapeHtml(s: String): String =
    s.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")

  private fun getField(fields: Map<String, String>, name: String): String {
    val clean = name.trim()
    fields[clean]?.let { return it }
    for ((k, v) in fields) {
      if (k.equals(clean, ignoreCase = true)) return v
    }
    return ""
  }

  private fun renderFurigana(html: String, mode: String): String {
    return FURIGANA_REGEX.replace(html) { m ->
      val base = m.groupValues[1]
      val reading = m.groupValues[2]
      val lowerReading = reading.trim().lowercase()
      if (lowerReading.startsWith("sound:") ||
        lowerReading == "latex" ||
        lowerReading == "/latex" ||
        lowerReading == "$" ||
        lowerReading == "/$" ||
        lowerReading == "$$" ||
        lowerReading == "/$$"
      ) {
        return@replace m.value
      }
      when (mode) {
        "kana" -> reading
        "kanji" -> base
        else -> "<ruby>$base<rt>$reading</rt></ruby>"
      }
    }
  }

  private fun renderCloze(
    rawHtml: String,
    targetOrd: Int,
    isFront: Boolean,
    clozeOnly: Boolean = false,
  ): Pair<String, List<String>> {
    val targetNum = targetOrd + 1
    val matched = mutableListOf<String>()
    val spans = scanClozeSpans(rawHtml)
    if (spans.isEmpty()) {
      return (if (clozeOnly && isFront) "" else rawHtml) to matched
    }
    val sb = StringBuilder(rawHtml.length + 64)
    var cursor = 0
    for (sp in spans) {
      if (!clozeOnly) {
        sb.append(rawHtml, cursor, sp.start)
      }
      if (sp.num == targetNum) {
        val plainAns = stripHtmlToText(sp.answer)
        matched.add(plainAns)
        if (isFront) {
          val displayHint = sp.hint.trim().ifEmpty { "..." }
          val encAns = escapeHtml(plainAns)
          val encHint = escapeHtml(displayHint)
          sb.append("""<span class="lumen-cloze lumen-cloze-hidden" data-cloze-answer="$encAns">[$encHint]</span>""")
        } else {
          sb.append("""<span class="lumen-cloze lumen-cloze-revealed">${sp.answer}</span>""")
        }
      } else if (!clozeOnly) {
        sb.append(sp.answer)
      }
      cursor = sp.endExclusive
    }
    if (!clozeOnly) {
      sb.append(rawHtml, cursor, rawHtml.length)
    }
    if (clozeOnly && isFront && matched.isEmpty()) return "" to matched
    return sb.toString() to matched
  }

  private fun expandConditionals(
    template: String,
    fields: Map<String, String>,
    specials: Map<String, String>,
  ): String {
    var out = template
    repeat(8) {
      val next = CONDITIONAL_REGEX.replace(out) { m ->
        val kind = m.groupValues[1]
        val fieldKey = m.groupValues[2].trim()
        val body = m.groupValues[3]
        val value = specials[fieldKey] ?: getField(fields, fieldKey)
        val nonEmpty = stripHtmlToText(value).isNotEmpty() ||
          value.contains("<img", ignoreCase = true) ||
          value.contains("<svg", ignoreCase = true) ||
          value.contains("[sound:", ignoreCase = true)
        if (kind == "#") {
          if (nonEmpty) body else ""
        } else {
          if (nonEmpty) "" else body
        }
      }
      if (next == out) return out
      out = next
    }
    return out
  }

  /**
   * Clean offline math formatter converting common Anki LaTeX (`\(...\)`, `\[...\]`, `[latex]...[/latex]`,
   * `[$]...[/$]`) into crisp styled HTML (fractions, superscripts, subscripts, Greek & math symbols).
   */
  fun formatMathOffline(html: String): String {
    fun texToPrettyHtml(rawTex: String, block: Boolean): String {
      // Strip real HTML tags BEFORE decoding &lt; / &gt; so inequalities like `a < b` survive intact!
      var s = rawTex
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</?[a-zA-Z][^>]*>"""), "")
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .trim()
      if (s.isEmpty()) return ""
      // Escape literal < and > for safe HTML output before inserting formatting spans
      s = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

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
      // Multi-pass inner-first expansion so nested constructs like \frac{1}{\sqrt{2}} resolve cleanly
      repeat(3) {
        s = Regex("""\\(?:text|mathrm|mathbf|mathit)\{([^{}]+)\}""").replace(s) { it.groupValues[1] }
        s = Regex("""\\sqrt\{([^{}]+)\}""").replace(s) { m -> "√(${m.groupValues[1]})" }
        s = Regex("""\^\{([^{}]+)\}""").replace(s) { "<sup>${it.groupValues[1]}</sup>" }
        s = Regex("""_\{([^{}]+)\}""").replace(s) { "<sub>${it.groupValues[1]}</sub>" }
        s = Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}""").replace(s) { m ->
          """<span class="lumen-frac"><span class="num">${m.groupValues[1]}</span><span class="den">${m.groupValues[2]}</span></span>"""
        }
      }
      s = Regex("""\^([A-Za-z0-9+-])""").replace(s) { "<sup>${it.groupValues[1]}</sup>" }
      s = Regex("""_([A-Za-z0-9+-])""").replace(s) { "<sub>${it.groupValues[1]}</sub>" }

      return if (block) {
        """<div class="lumen-math-block">$s</div>"""
      } else {
        """<span class="lumen-math-inline">$s</span>"""
      }
    }

    var out = html
    out = Regex("""\\\[([\s\S]*?)\\\]""").replace(out) { texToPrettyHtml(it.groupValues[1], true) }
    out = Regex("""\[\$\$\]([\s\S]*?)\[/\$\$\]""", RegexOption.IGNORE_CASE).replace(out) { texToPrettyHtml(it.groupValues[1], true) }
    out = Regex("""\[latex]([\s\S]*?)\[/latex]""", RegexOption.IGNORE_CASE).replace(out) { texToPrettyHtml(it.groupValues[1], true) }
    out = Regex("""\\\(([\s\S]*?)\\\)""").replace(out) { texToPrettyHtml(it.groupValues[1], false) }
    out = Regex("""\[\$]([\s\S]*?)\[/\$]""", RegexOption.IGNORE_CASE).replace(out) { texToPrettyHtml(it.groupValues[1], false) }
    return out
  }

  private fun rewriteMediaAndSounds(
    html: String,
    importId: String,
    audiosOut: MutableList<RenderedAnkiAudio>,
  ): String {
    val seen = audiosOut.map { it.filename.lowercase() }.toMutableSet()
    var out = SOUND_REGEX.replace(html) { m ->
      val filename = m.groupValues[1].trim()
      if (filename.isEmpty()) return@replace ""
      val url = buildMediaUrl(importId, filename)
      if (seen.add(filename.lowercase())) {
        audiosOut.add(RenderedAnkiAudio(filename = filename, url = url))
      }
      val escUrl = escapeHtml(url)
      val escName = escapeHtml(filename)
      """<button type="button" class="lumen-audio-pill" data-audio-url="$escUrl">🔊 $escName</button>"""
    }

    fun rewriteSrc(raw: String): String {
      val s = raw.trim()
      if (s.isEmpty() ||
        s.startsWith("http://", true) ||
        s.startsWith("https://", true) ||
        s.startsWith("data:", true) ||
        s.startsWith("#")
      ) return s
      return buildMediaUrl(importId, s)
    }

    out = ATTR_URL_REGEX.replace(out) { m ->
      val attr = m.groupValues[1]
      val q = m.groupValues[2]
      val v = m.groupValues[3]
      if (attr.startsWith("href", ignoreCase = true) &&
        (v.startsWith("mailto:", true) || v.startsWith("javascript:", true) || v.startsWith("#"))
      ) {
        m.value
      } else {
        "$attr$q${rewriteSrc(v)}$q"
      }
    }

    out = CSS_URL_REGEX.replace(out) { m ->
      val q = m.groupValues[1]
      val v = m.groupValues[2]
      "url($q${rewriteSrc(v)}$q)"
    }
    return out
  }

  private fun sanitizeHtml(html: String): String {
    return html
      .replace(Regex("""<(script|iframe|object|embed|applet|form|meta|link|base)\b[\s\S]*?</\1\s*>""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""</?(script|iframe|object|embed|applet|form|meta|link|base)\b[^>]*>""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""(?<=[\s"'/>])(on[a-z0-9_-]+|srcdoc|formaction)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\b(href|src|xlink:href|action)\s*=\s*(["']?)\s*(?:javascript|vbscript|file|data\s*:\s*text/html)\s*:[^"'\s>]*\2""", RegexOption.IGNORE_CASE), """$1="#"""")
  }

  fun scopeCss(rawCss: String, importId: String): String {
    if (rawCss.isBlank()) return ""
    var css = rawCss
      .replace(Regex("""</style""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""@import[^;]+;""", RegexOption.IGNORE_CASE), "")
    css = CSS_URL_REGEX.replace(css) { m ->
      val q = m.groupValues[1]
      val v = m.groupValues[2].trim()
      if (v.isEmpty() || v.startsWith("http", true) || v.startsWith("data:", true)) {
        m.value
      } else {
        "url($q${buildMediaUrl(importId, v)}$q)"
      }
    }
    return css
  }

  fun renderCard(card: AnkiCard): RenderedAnkiCard {
    val shortDeck = card.deckName.substringAfterLast("::").trim().ifEmpty { card.deckName }
    val specials = mapOf(
      "Tags" to card.tags.joinToString(" "),
      "Deck" to card.deckName,
      "Subdeck" to shortDeck,
      "Type" to card.modelName,
      "Card" to card.templateName,
    )

    var expectedType: String? = null

    fun evalTemplate(rawTpl: String, isFront: Boolean, frontSideRendered: String? = null): String {
      val expanded = expandConditionals(rawTpl, card.fields, specials)
      return PLACEHOLDER_REGEX.replace(expanded) { m ->
        val expr = m.groupValues[1].trim()
        if (expr.isEmpty()) return@replace ""
        if (expr == "FrontSide") return@replace frontSideRendered.orEmpty()
        specials[expr]?.let { return@replace escapeHtml(it) }

        val parts = expr.split(":")
        val fieldName = parts.last().trim()
        val mods = parts.dropLast(1).map { it.trim().lowercase() }
        var value = getField(card.fields, fieldName)

        if ("type" in mods) {
          expectedType = if ("cloze" in mods) {
            val (_, answers) = renderCloze(value, card.ord, isFront = true, clozeOnly = true)
            answers.joinToString(" ").ifEmpty { stripHtmlToText(value) }
          } else {
            stripHtmlToText(value)
          }
          return@replace ""
        }

        if ("cloze" in mods || "cloze-only" in mods) {
          value = renderCloze(value, card.ord, isFront, "cloze-only" in mods).first
        } else if (card.isCloze && CLOZE_OPEN_REGEX.containsMatchIn(value)) {
          value = renderCloze(value, card.ord, isFront, false).first
        }

        if ("text" in mods) value = escapeHtml(stripHtmlToText(value))
        when {
          "furigana" in mods -> value = renderFurigana(value, "furigana")
          "kana" in mods -> value = renderFurigana(value, "kana")
          "kanji" in mods -> value = renderFurigana(value, "kanji")
        }

        if ("hint" in mods) {
          if (stripHtmlToText(value).isEmpty() && !value.contains("<img", true)) return@replace ""
          return@replace """<details class="lumen-hint-box"><summary>💡 Ver pista: ${escapeHtml(fieldName)}</summary><div class="lumen-hint-body">$value</div></details>"""
        }

        value
      }
    }

    val frontAudios = mutableListOf<RenderedAnkiAudio>()
    val backAudios = mutableListOf<RenderedAnkiAudio>()

    val frontRaw = evalTemplate(card.qfmt, isFront = true)
    val frontHtml = formatMathOffline(
      rewriteMediaAndSounds(sanitizeHtml(frontRaw), card.importId, frontAudios),
    )

    val frontForBack = sanitizeHtml(frontRaw).replace(SOUND_REGEX, "")
    val backRaw = evalTemplate(card.afmt, isFront = false, frontSideRendered = frontForBack)
    val backHtml = formatMathOffline(
      rewriteMediaAndSounds(sanitizeHtml(backRaw), card.importId, backAudios),
    )

    val firstField = card.fieldOrder.getOrNull(0)?.let { card.fields[it] }.orEmpty()
    val secondField = card.fieldOrder.getOrNull(1)?.let { card.fields[it] }.orEmpty()
    val plainFront = stripHtmlToText(frontHtml).ifEmpty { stripHtmlToText(firstField) }.ifEmpty { "(Tarjeta visual)" }
    val plainBack = if (card.isCloze) {
      renderCloze(firstField, card.ord, isFront = true).second.joinToString(" · ").ifEmpty { stripHtmlToText(backHtml) }
    } else {
      val split = HR_ANSWER_REGEX.split(backHtml)
      val ansPart = if (split.size > 1) split.drop(1).joinToString(" ") else secondField.ifEmpty { backHtml }
      stripHtmlToText(ansPart).ifEmpty { stripHtmlToText(secondField) }.ifEmpty { stripHtmlToText(backHtml) }
    }

    return RenderedAnkiCard(
      frontHtml = frontHtml,
      backHtml = backHtml,
      frontAudios = frontAudios,
      backAudios = backAudios,
      expectedTypeAnswer = expectedType,
      plainFrontPreview = plainFront.take(220),
      plainBackPreview = plainBack.take(220),
      scopedCss = scopeCss(card.css, card.importId),
    )
  }

  /**
   * Builds a complete themed HTML document for our Android Compose WebView card viewport.
   */
  fun buildCardWebViewDocument(
    bodyHtml: String,
    deckCss: String,
    theme: AnkiStudyTheme,
  ): String {
    val (bg, fg, border, accent) = when (theme) {
      AnkiStudyTheme.LIGHT -> listOf("#FFFFFF", "#1B2130", "rgba(27,33,48,0.14)", "#2B4C8C")
      AnkiStudyTheme.SEPIA -> listOf("#F8F1DF", "#2E2416", "rgba(110,82,36,0.22)", "#9A5B00")
      AnkiStudyTheme.OLED -> listOf("#0A0D12", "#F3F6FC", "rgba(255,255,255,0.16)", "#F5BA4B")
      AnkiStudyTheme.DARK -> listOf("#182030", "#F0F3FA", "rgba(148,168,209,0.22)", "#F5BA4B")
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
            padding: 16px 14px;
            background: $bg !important;
            color: $fg !important;
            font-family: -apple-system, Roboto, "Segoe UI", sans-serif;
            font-size: 19px;
            line-height: 1.6;
            text-align: center;
            word-break: break-word;
          }
          .card { background: transparent !important; color: inherit !important; }
          img, svg {
            max-width: 100% !important;
            height: auto !important;
            border-radius: 12px;
            margin: 10px auto;
            display: block;
          }
          hr { border: none; border-top: 1px dashed $border; margin: 18px 0; }
          table { margin: 10px auto; border-collapse: collapse; font-size: 15px; max-width: 100%; }
          th, td { border: 1px solid $border; padding: 6px 10px; }
          .lumen-cloze { display: inline-block; padding: 2px 9px; border-radius: 8px; font-weight: 800; }
          .lumen-cloze-hidden { background: rgba(125,166,255,0.22); color: #7da6ff; border: 1px dashed rgba(125,166,255,0.7); }
          .lumen-cloze-hidden.peeked, .lumen-cloze-revealed { background: rgba(76,217,140,0.22); color: #4cd98c; border: 1px solid rgba(76,217,140,0.6); }
          .lumen-audio-pill {
            display: inline-flex; align-items: center; gap: 6px; padding: 6px 13px; margin: 4px;
            border-radius: 999px; border: 1px solid rgba(125,166,255,0.45);
            background: rgba(125,166,255,0.16); color: inherit; font-size: 14px; font-weight: 600;
          }
          .lumen-hint-box {
            margin: 10px auto; text-align: left; border-radius: 12px; padding: 10px 14px;
            background: rgba(245,186,75,0.12); border: 1px solid rgba(245,186,75,0.38); font-size: 15px;
          }
          .lumen-hint-box summary { font-weight: 700; color: $accent; }
          .lumen-math-block { display: block; margin: 12px auto; font-family: Georgia, serif; font-size: 21px; }
          .lumen-math-inline { font-family: Georgia, serif; }
          .lumen-frac { display: inline-flex; flex-direction: column; align-items: center; vertical-align: middle; margin: 0 3px; font-size: 0.85em; }
          .lumen-frac .num { border-bottom: 1px solid currentColor; padding: 0 3px; }
          .lumen-frac .den { padding: 0 3px; }
          #io-wrapper { position: relative; display: inline-block; max-width: 100%; }
          #io-wrapper img, #io-overlay img { margin: 0 !important; border-radius: 0 !important; }
          #io-overlay { position: absolute; top: 0; left: 0; width: 100%; height: 100%; pointer-events: none; }
          $deckCss
        </style>
        <script>
          function lumenPlayAudio(url) {
            if (url && window.LumenAnkiBridge && window.LumenAnkiBridge.playAudio) {
              window.LumenAnkiBridge.playAudio(url);
            }
          }
          function lumenToggleCloze(el) {
            var ans = el.getAttribute('data-cloze-answer') || '';
            if (!ans) return;
            if (el.classList.contains('peeked')) {
              el.classList.remove('peeked');
              el.textContent = el.getAttribute('data-orig-hint') || '[...]';
            } else {
              if (!el.getAttribute('data-orig-hint')) el.setAttribute('data-orig-hint', el.textContent || '[...]');
              el.classList.add('peeked');
              el.textContent = ans;
            }
          }
          document.addEventListener('click', function(ev) {
            var t = ev.target;
            if (!t || !t.closest) return;
            var audioBtn = t.closest('.lumen-audio-pill');
            if (audioBtn) {
              ev.preventDefault();
              lumenPlayAudio(audioBtn.getAttribute('data-audio-url') || '');
              return;
            }
            var clozeEl = t.closest('.lumen-cloze-hidden');
            if (clozeEl) {
              ev.preventDefault();
              lumenToggleCloze(clozeEl);
              return;
            }
            var linkEl = t.closest('a[href]');
            if (linkEl) {
              ev.preventDefault();
              return;
            }
            if (t.tagName === 'IMG' && t.src && window.LumenAnkiBridge && window.LumenAnkiBridge.zoomImage) {
              window.LumenAnkiBridge.zoomImage(t.src);
            }
          });
        </script>
      </head>
      <body class="card">
        $bodyHtml
      </body>
      </html>
    """.trimIndent()
  }

  fun diffTypedAnswer(typedRaw: String, expectedRaw: String): TypedDiffResult {
    val typed = typedRaw.trim()
    val expected = expectedRaw.trim()
    if (expected.isEmpty()) return TypedDiffResult(emptyList(), true, 100)
    if (typed.equals(expected, ignoreCase = true)) {
      return TypedDiffResult(listOf(TypedDiffSegment(expected, DiffSegmentStatus.MATCH)), true, 100)
    }

    val n = typed.length
    val m = expected.length
    if (n * m > 40_000) {
      val list = mutableListOf<TypedDiffSegment>()
      if (typed.isNotEmpty()) list.add(TypedDiffSegment(typed, DiffSegmentStatus.EXTRA))
      list.add(TypedDiffSegment(expected, DiffSegmentStatus.MISSING))
      return TypedDiffResult(list, false, 0)
    }

    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
      for (j in m - 1 downTo 0) {
        dp[i][j] = if (typed[i].lowercaseChar() == expected[j].lowercaseChar()) {
          dp[i + 1][j + 1] + 1
        } else {
          max(dp[i + 1][j], dp[i][j + 1])
        }
      }
    }

    val raw = mutableListOf<TypedDiffSegment>()
    var i = 0
    var j = 0
    var matched = 0
    while (i < n && j < m) {
      if (typed[i].lowercaseChar() == expected[j].lowercaseChar()) {
        raw.add(TypedDiffSegment(expected[j].toString(), DiffSegmentStatus.MATCH))
        matched++
        i++
        j++
      } else if (dp[i + 1][j] >= dp[i][j + 1]) {
        raw.add(TypedDiffSegment(typed[i].toString(), DiffSegmentStatus.EXTRA))
        i++
      } else {
        raw.add(TypedDiffSegment(expected[j].toString(), DiffSegmentStatus.MISSING))
        j++
      }
    }
    while (i < n) raw.add(TypedDiffSegment(typed[i++].toString(), DiffSegmentStatus.EXTRA))
    while (j < m) raw.add(TypedDiffSegment(expected[j++].toString(), DiffSegmentStatus.MISSING))

    val merged = mutableListOf<TypedDiffSegment>()
    for (seg in raw) {
      val last = merged.lastOrNull()
      if (last != null && last.status == seg.status) {
        merged[merged.lastIndex] = last.copy(text = last.text + seg.text)
      } else {
        merged.add(seg)
      }
    }
    val pct = ((matched.toDouble() / max(max(n, m), 1)) * 100.0).toInt()
    return TypedDiffResult(merged, false, pct)
  }
}
