package com.lumenpdf.reader.markdown

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream

/**
 * Converts a Markdown (`.md`) document into a crisp, vector-text paginated A4 PDF file
 * (and generates styled `"MD"` cover thumbnails for the Library Grid) across Android 6.0–16.
 */
object MarkdownPdfConverter {

  private const val PAGE_W = 595
  private const val PAGE_H = 842
  private const val MARGIN_X = 48f
  private const val MARGIN_TOP = 52f
  private const val MARGIN_BOTTOM = 52f
  private const val CONTENT_W = (PAGE_W - 96)

  private fun cleanInlineForPdf(text: String): String {
    return text
      .replace(Regex("""!\[([^\]]*)]\([^)]+\)"""), "[Imagen: $1]")
      .replace(Regex("""\[([^\]]+)]\(([^)]+)\)"""), "$1 ($2)")
      .replace(Regex("""\$\$([\s\S]+?)\$\$"""), "$1")
      .replace(Regex("""\$([^$\n]+)\$"""), "$1")
      .replace(Regex("""\\\(([\s\S]+?)\\\)"""), "$1")
      .replace(Regex("""\\\[([\s\S]+?)\\\]"""), "$1")
      .replace(Regex("""\{\{c\d+::([\s\S]*?)(?:::[\s\S]*?)?\}\}""", RegexOption.IGNORE_CASE), "[$1]")
      .replace("\\alpha", "α")
      .replace("\\beta", "β")
      .replace("\\gamma", "γ")
      .replace("\\delta", "δ")
      .replace("\\Delta", "Δ")
      .replace("\\pi", "π")
      .replace("\\sigma", "σ")
      .replace("\\omega", "ω")
      .replace("\\infty", "∞")
      .replace("\\pm", "±")
      .replace("\\times", "×")
      .replace("\\leq", "≤")
      .replace("\\geq", "≥")
      .replace("\\neq", "≠")
      .replace("\\rightarrow", "→")
      .replace("\\to", "→")
      .replace(Regex("""\\frac\{([^{}]+)\}\{([^{}]+)\}"""), "($1)/($2)")
      .replace(Regex("""\\sqrt\{([^{}]+)\}"""), "√($1)")
      .replace(Regex("""(\*\*\*|\*\*|__|~~|==|`)"""), "")
      .replace(Regex("""(^|[^*])\*([^*\n]+)\*(?!\*)"""), "$1$2")
  }

  @Suppress("DEPRECATION")
  private fun buildStaticLayout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout {
    return StaticLayout(
      text,
      paint,
      width.coerceAtLeast(40),
      Layout.Alignment.ALIGN_NORMAL,
      1.28f,
      0f,
      false,
    )
  }

  fun convertMarkdownToPdfFile(
    rawMarkdown: String,
    fallbackTitle: String,
    destFile: File,
  ): Int {
    val (frontmatter, body) = MarkdownEngine.extractFrontmatter(rawMarkdown)
    val docTitle = frontmatter.title ?: fallbackTitle.ifBlank { "Documento Markdown" }

    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(30, 38, 52)
      textSize = 11f
      typeface = Typeface.SANS_SERIF
    }
    val boldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(22, 36, 68)
      textSize = 11f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val italicPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(55, 68, 92)
      textSize = 10.5f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
    }
    val monoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(32, 42, 60)
      textSize = 9.2f
      typeface = Typeface.MONOSPACE
    }
    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(125, 135, 152)
      textSize = 8.5f
      textAlign = Paint.Align.CENTER
    }
    val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.rgb(243, 246, 251)
    }
    val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 0.7f
      color = Color.rgb(214, 221, 234)
    }
    val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.rgb(66, 114, 206)
    }

    val pdf = PdfDocument()
    try {
      var pageNumber = 1
      var currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create())
      var cursorY = MARGIN_TOP

      fun finishCurrentAndStartNext() {
        currentPage.canvas.drawText(
          "${docTitle.take(54)}  •  Pág. $pageNumber",
          PAGE_W / 2f,
          PAGE_H - 22f,
          footerPaint,
        )
        pdf.finishPage(currentPage)
        pageNumber++
        currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create())
        cursorY = MARGIN_TOP
      }

      fun ensureSpace(needed: Float) {
        if (cursorY + needed > PAGE_H - MARGIN_BOTTOM) {
          finishCurrentAndStartNext()
        }
      }

      fun drawLayout(layout: StaticLayout, x: Float) {
        ensureSpace(layout.height.toFloat())
        val c = currentPage.canvas
        c.save()
        c.translate(x, cursorY)
        layout.draw(c)
        c.restore()
        cursorY += layout.height + 5f
      }

      // Optional header banner when document does not start with `# `
      val firstNonEmpty = body.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
      if (!firstNonEmpty.startsWith("# ")) {
        val hPaint = TextPaint(boldPaint).apply { textSize = 19f }
        drawLayout(buildStaticLayout(docTitle, hPaint, CONTENT_W), MARGIN_X)
        currentPage.canvas.drawLine(MARGIN_X, cursorY, PAGE_W - MARGIN_X, cursorY, boxStrokePaint)
        cursorY += 12f
      }

      val lines = body.split('\n')
      var i = 0
      while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
          cursorY += 5f
          i++
          continue
        }

        // 1. Fenced code block
        val fence = Regex("""^(`{3,}|~{3,})\s*([^\s`~]*)""").find(trimmed)
        if (fence != null) {
          val marker = fence.groupValues[1]
          val codeLines = mutableListOf<String>()
          i++
          while (i < lines.size && !lines[i].trim().startsWith(marker)) {
            codeLines.add(lines[i])
            i++
          }
          if (i < lines.size) i++

          for (chunk in codeLines.ifEmpty { listOf("") }.chunked(28)) {
            val layout = buildStaticLayout(chunk.joinToString("\n"), monoPaint, CONTENT_W - 20)
            val boxH = layout.height + 16f
            ensureSpace(boxH + 6f)
            val rect = RectF(MARGIN_X, cursorY, PAGE_W - MARGIN_X, cursorY + boxH)
            currentPage.canvas.drawRoundRect(rect, 6f, 6f, boxFillPaint)
            currentPage.canvas.drawRoundRect(rect, 6f, 6f, boxStrokePaint)
            currentPage.canvas.save()
            currentPage.canvas.translate(MARGIN_X + 10f, cursorY + 8f)
            layout.draw(currentPage.canvas)
            currentPage.canvas.restore()
            cursorY += boxH + 8f
          }
          continue
        }

        // 2. Heading
        val hm = Regex("""^(#{1,6})\s+(.+?)\s*#*$""").find(trimmed)
        if (hm != null) {
          val lvl = hm.groupValues[1].length
          val size = when (lvl) {
            1 -> 18.5f
            2 -> 15f
            3 -> 13f
            else -> 11.5f
          }
          cursorY += if (lvl <= 2) 8f else 4f
          val hPaint = TextPaint(boldPaint).apply { textSize = size }
          drawLayout(buildStaticLayout(cleanInlineForPdf(hm.groupValues[2]), hPaint, CONTENT_W), MARGIN_X)
          if (lvl <= 2) {
            currentPage.canvas.drawLine(MARGIN_X, cursorY - 2f, PAGE_W - MARGIN_X, cursorY - 2f, boxStrokePaint)
            cursorY += 5f
          }
          i++
          continue
        }

        // 3. Horizontal rule
        if (Regex("""^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$""").matches(trimmed)) {
          ensureSpace(14f)
          currentPage.canvas.drawLine(MARGIN_X, cursorY + 5f, PAGE_W - MARGIN_X, cursorY + 5f, boxStrokePaint)
          cursorY += 14f
          i++
          continue
        }

        // 4. Blockquote / GitHub Alert
        if (trimmed.startsWith(">")) {
          val qLines = mutableListOf<String>()
          while (i < lines.size && lines[i].trim().startsWith(">")) {
            qLines.add(
              cleanInlineForPdf(
                lines[i].trim().replaceFirst(Regex("""^>\s?"""), "")
                  .replaceFirst(Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\s*""", RegexOption.IGNORE_CASE), "[$1] "),
              ),
            )
            i++
          }
          val text = qLines.filter { it.isNotBlank() }.joinToString("\n")
          if (text.isNotEmpty()) {
            val layout = buildStaticLayout(text, italicPaint, CONTENT_W - 22)
            val boxH = layout.height + 14f
            ensureSpace(boxH + 6f)
            val rect = RectF(MARGIN_X, cursorY, PAGE_W - MARGIN_X, cursorY + boxH)
            currentPage.canvas.drawRoundRect(rect, 5f, 5f, boxFillPaint)
            currentPage.canvas.drawRect(MARGIN_X, cursorY, MARGIN_X + 3.5f, cursorY + boxH, accentBarPaint)
            currentPage.canvas.save()
            currentPage.canvas.translate(MARGIN_X + 12f, cursorY + 7f)
            layout.draw(currentPage.canvas)
            currentPage.canvas.restore()
            cursorY += boxH + 7f
          }
          continue
        }

        // 5. Lists & Checklists
        val lm = Regex("""^(\s*)([-*+]|\d+\.)\s+(.+)$""").find(raw)
        if (lm != null) {
          val indent = (lm.groupValues[1].length / 2).coerceAtMost(3) * 14f
          var itemText = lm.groupValues[3].trim()
          val tm = Regex("""^\[([ xX])]\s+(.+)$""").find(itemText)
          val prefix = when {
            tm != null && tm.groupValues[1].equals("x", true) -> "☑ "
            tm != null -> "☐ "
            lm.groupValues[2].endsWith('.') -> "${lm.groupValues[2]} "
            else -> "• "
          }
          if (tm != null) itemText = tm.groupValues[2]
          val availW = (CONTENT_W - indent.toInt()).coerceAtLeast(80)
          drawLayout(buildStaticLayout(prefix + cleanInlineForPdf(itemText), bodyPaint, availW), MARGIN_X + indent)
          i++
          continue
        }

        // 6. Table Row
        if (trimmed.contains('|')) {
          if (Regex("""^\|?[\s:-]+\|[\s|:-]*$""").matches(trimmed)) {
            i++
            continue
          }
          val row = trimmed.trim('|').split('|').joinToString("   |   ") { cleanInlineForPdf(it.trim()) }
          val layout = buildStaticLayout(row, bodyPaint, CONTENT_W - 14)
          val boxH = layout.height + 10f
          ensureSpace(boxH + 2f)
          val rect = RectF(MARGIN_X, cursorY, PAGE_W - MARGIN_X, cursorY + boxH)
          currentPage.canvas.drawRect(rect, boxFillPaint)
          currentPage.canvas.drawRect(rect, boxStrokePaint)
          currentPage.canvas.save()
          currentPage.canvas.translate(MARGIN_X + 7f, cursorY + 5f)
          layout.draw(currentPage.canvas)
          currentPage.canvas.restore()
          cursorY += boxH + 1f
          i++
          continue
        }

        // 7. Regular paragraph
        drawLayout(buildStaticLayout(cleanInlineForPdf(trimmed), bodyPaint, CONTENT_W), MARGIN_X)
        i++
      }

      currentPage.canvas.drawText(
        "${docTitle.take(54)}  •  Pág. $pageNumber",
        PAGE_W / 2f,
        PAGE_H - 22f,
        footerPaint,
      )
      pdf.finishPage(currentPage)

      FileOutputStream(destFile).use { out ->
        pdf.writeTo(out)
      }
      return pageNumber
    } finally {
      pdf.close()
    }
  }

  /**
   * Renders a clean `"MD"` editorial cover thumbnail JPEG for `.md` items in the Android Library Grid.
   */
  fun saveMarkdownThumbnail(title: String, rawMarkdown: String, thumbFile: File) {
    val w = 320
    val h = 420
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    try {
      val canvas = Canvas(bmp)
      val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
          0f, 0f, w.toFloat(), h.toFloat(),
          Color.parseColor("#182235"),
          Color.parseColor("#101726"),
          Shader.TileMode.CLAMP,
        )
      }
      canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

      val barPaint = Paint().apply { color = Color.parseColor("#7DA6FF") }
      canvas.drawRect(0f, 0f, w.toFloat(), 8f, barPaint)

      val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 125, 166, 255) }
      canvas.drawRoundRect(RectF(22f, 24f, 84f, 50f), 8f, 8f, badgeBg)
      val badgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#93B6FF")
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
      }
      canvas.drawText("MD", 41f, 42f, badgeTxt)

      val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3F6FC")
        textSize = 19f
        typeface = Typeface.DEFAULT_BOLD
      }
      val titleLayout = buildStaticLayout(title.take(64), titlePaint, w - 44)
      canvas.save()
      canvas.translate(22f, 68f)
      titleLayout.draw(canvas)
      canvas.restore()

      var y = (82f + titleLayout.height).coerceAtMost(175f)
      val divPaint = Paint().apply { color = Color.argb(35, 255, 255, 255) }
      canvas.drawLine(22f, y, (w - 22).toFloat(), y, divPaint)
      y += 22f

      val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12.5f
      }
      val (_, body) = MarkdownEngine.extractFrontmatter(rawMarkdown)
      body.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(10)
        .forEach { ln ->
          if (y <= h - 24f) {
            if (ln.startsWith("#")) {
              linePaint.color = Color.parseColor("#F5BA4B")
              linePaint.typeface = Typeface.DEFAULT_BOLD
              canvas.drawText(ln.trimStart('#', ' ').take(34), 22f, y, linePaint)
            } else {
              linePaint.color = Color.argb(185, 226, 232, 245)
              linePaint.typeface = Typeface.SANS_SERIF
              canvas.drawText(ln.replace(Regex("[*_`>]"), "").take(38), 22f, y, linePaint)
            }
            y += 22f
          }
        }

      FileOutputStream(thumbFile).use { out ->
        bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
      }
    } finally {
      bmp.recycle()
    }
  }
}
