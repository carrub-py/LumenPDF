package com.lumenpdf.reader.pdf

import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.StickyNote
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object AnnotationGeometry {

  private fun newDayFormat(): SimpleDateFormat =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }

  /**
   * Compact binary packing for normalized (x, y) stroke points.
   * 8 bytes per point (two little-endian 32-bit floats).
   */
  fun encodePoints(points: List<NormalizedPoint>): ByteArray {
    val buffer = ByteBuffer.allocate(points.size * 8).order(ByteOrder.LITTLE_ENDIAN)
    for (p in points) {
      buffer.putFloat(p.x.coerceIn(0f, 1f))
      buffer.putFloat(p.y.coerceIn(0f, 1f))
    }
    return buffer.array()
  }

  fun decodePoints(bytes: ByteArray): List<NormalizedPoint> {
    if (bytes.size < 8) return emptyList()
    val count = bytes.size / 8
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val result = ArrayList<NormalizedPoint>(count)
    repeat(count) {
      val x = buffer.float
      val y = buffer.float
      result.add(NormalizedPoint(x, y))
    }
    return result
  }

  fun normalizeRotationDegrees(deg: Int): Int {
    val mod = ((deg % 360) + 360) % 360
    return when (mod) {
      90, 180, 270 -> mod
      else -> 0
    }
  }

  /** Maps a canonical 0° normalized PDF point into clockwise-rotated view coordinates. */
  fun rotatePointPageToView(pt: NormalizedPoint, rotationDegrees: Int): NormalizedPoint {
    return when (normalizeRotationDegrees(rotationDegrees)) {
      90 -> NormalizedPoint(1f - pt.y, pt.x)
      180 -> NormalizedPoint(1f - pt.x, 1f - pt.y)
      270 -> NormalizedPoint(pt.y, 1f - pt.x)
      else -> pt
    }
  }

  /** Inverse-maps a clockwise-rotated view point back into canonical 0° normalized PDF coordinates. */
  fun rotatePointViewToPage(pt: NormalizedPoint, rotationDegrees: Int): NormalizedPoint {
    return when (normalizeRotationDegrees(rotationDegrees)) {
      90 -> NormalizedPoint(pt.y, 1f - pt.x)
      180 -> NormalizedPoint(1f - pt.x, 1f - pt.y)
      270 -> NormalizedPoint(1f - pt.y, pt.x)
      else -> pt
    }
  }

  /**
   * Snaps a finger drag to a clean horizontal or vertical line so highlighting or underlining
   * lines of text with a finger looks sharp and straight even on scanned PDFs.
   */
  fun snapStraightLine(start: NormalizedPoint, end: NormalizedPoint): List<NormalizedPoint> {
    val dx = abs(end.x - start.x)
    val dy = abs(end.y - start.y)
    val snappedEnd = if (dx >= dy) {
      NormalizedPoint(end.x.coerceIn(0f, 1f), start.y.coerceIn(0f, 1f))
    } else {
      NormalizedPoint(start.x.coerceIn(0f, 1f), end.y.coerceIn(0f, 1f))
    }
    return listOf(
      NormalizedPoint(start.x.coerceIn(0f, 1f), start.y.coerceIn(0f, 1f)),
      snappedEnd,
    )
  }

  /**
   * Normalizes two corner points of a finger-drawn highlight box into [topLeft, bottomRight].
   */
  fun normalizeRectPoints(start: NormalizedPoint, end: NormalizedPoint): List<NormalizedPoint> {
    val left = min(start.x, end.x).coerceIn(0f, 1f)
    val top = min(start.y, end.y).coerceIn(0f, 1f)
    val right = max(start.x, end.x).coerceIn(0f, 1f)
    val bottom = max(start.y, end.y).coerceIn(0f, 1f)
    return listOf(NormalizedPoint(left, top), NormalizedPoint(right, bottom))
  }

  /**
   * Drops redundant near-identical touch samples to keep strokes smooth and lightweight.
   */
  fun simplifyPoints(
    points: List<NormalizedPoint>,
    minDistanceNormalized: Float = 0.0022f,
  ): List<NormalizedPoint> {
    if (points.size <= 2) return points
    val minDistSq = minDistanceNormalized * minDistanceNormalized
    val out = ArrayList<NormalizedPoint>(points.size)
    out.add(points.first())
    var last = points.first()
    for (i in 1 until points.size - 1) {
      val current = points[i]
      val dx = current.x - last.x
      val dy = current.y - last.y
      if (dx * dx + dy * dy >= minDistSq) {
        out.add(current)
        last = current
      }
    }
    out.add(points.last())
    return out
  }

  /**
   * Checks whether a normalized touch point (x, y) hits a stroke (including rectangle box borders).
   */
  fun isPointNearStroke(
    x: Float,
    y: Float,
    stroke: AnnotationStroke,
    eraserRadiusNorm: Float = 0.022f,
  ): Boolean {
    val pts = stroke.points
    if (pts.isEmpty()) return false
    val threshold = eraserRadiusNorm + stroke.widthNormalized * 0.5f

    if (stroke.tool == AnnotationTool.RECTANGLE_BOX && pts.size >= 2) {
      val left = min(pts[0].x, pts[1].x)
      val top = min(pts[0].y, pts[1].y)
      val right = max(pts[0].x, pts[1].x)
      val bottom = max(pts[0].y, pts[1].y)
      val nearEdge =
        distancePointToSegment(x, y, left, top, right, top) <= threshold ||
          distancePointToSegment(x, y, right, top, right, bottom) <= threshold ||
          distancePointToSegment(x, y, right, bottom, left, bottom) <= threshold ||
          distancePointToSegment(x, y, left, bottom, left, top) <= threshold
      val insideSmallBox = x in left..right && y in top..bottom &&
        (right - left) < 0.14f && (bottom - top) < 0.14f
      return nearEdge || insideSmallBox
    }

    if (pts.size == 1) {
      return hypot(x - pts[0].x, y - pts[0].y) <= threshold
    }
    for (i in 0 until pts.size - 1) {
      val dist = distancePointToSegment(x, y, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y)
      if (dist <= threshold) return true
    }
    return false
  }

  fun distancePointToSegment(
    px: Float,
    py: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
  ): Float {
    val vx = x2 - x1
    val vy = y2 - y1
    val lenSq = vx * vx + vy * vy
    if (lenSq <= 1e-10f) {
      return hypot(px - x1, py - y1)
    }
    val t = (((px - x1) * vx + (py - y1) * vy) / lenSq).coerceIn(0f, 1f)
    val projX = x1 + t * vx
    val projY = y1 + t * vy
    return hypot(px - projX, py - projY)
  }

  fun clampWindowBrightness(brightness: Float): Float = brightness.coerceIn(0.01f, 1.0f)

  fun clampExtraDimAlpha(alpha: Float): Float = alpha.coerceIn(0f, 0.72f)

  fun clampWarmFilterAlpha(alpha: Float): Float = alpha.coerceIn(0f, 0.42f)

  fun clampHighlighterAlpha(alpha: Float): Float = alpha.coerceIn(0.22f, 0.68f)

  fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} KB"
    val mb = kb / 1024.0
    return if (mb < 10.0) String.format("%.1f MB", mb) else "${mb.toInt()} MB"
  }

  fun formatReadingDuration(totalSeconds: Long): String {
    val sec = totalSeconds.coerceAtLeast(0L)
    if (sec < 60L) return if (sec == 0L) "0 min" else "${sec} s"
    val totalMin = sec / 60L
    if (totalMin < 60L) return "$totalMin min"
    val hours = totalMin / 60L
    val remMin = totalMin % 60L
    return if (remMin == 0L) "${hours} h" else "${hours} h ${remMin} m"
  }

  fun todayDayKey(): String = newDayFormat().format(Date())

  fun computeStreakDays(activeDayKeys: Set<String>, todayKey: String = todayDayKey()): Int {
    if (activeDayKeys.isEmpty()) return 0
    val fmt = newDayFormat()
    val parsedToday = runCatching { fmt.parse(todayKey) }.getOrNull() ?: return 0
    val cal = Calendar.getInstance().apply { time = parsedToday }

    if (!activeDayKeys.contains(todayKey)) {
      cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    var streak = 0
    while (activeDayKeys.contains(fmt.format(cal.time))) {
      streak++
      cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    return streak
  }

  fun computeRenderWidth(
    viewportWidthPx: Int,
    zoomScale: Float,
    maxBitmapWidthPx: Int = 2200,
  ): Int {
    val base = max(720, viewportWidthPx)
    val qualityMultiplier = when {
      zoomScale >= 2.8f -> 2.4f
      zoomScale >= 1.7f -> 1.8f
      else -> 1.25f
    }
    return min((base * qualityMultiplier).toInt(), maxBitmapWidthPx)
  }

  fun buildStudyNotesSummaryText(
    documentTitle: String,
    bookmarks: List<PdfBookmark>,
    notesByPage: Map<Int, List<StickyNote>>,
    strokesByPage: Map<Int, List<AnnotationStroke>>,
  ): String = buildString {
    appendLine("# Resumen de lectura — $documentTitle")
    appendLine()
    if (bookmarks.isNotEmpty()) {
      appendLine("## Marcadores (${bookmarks.size})")
      bookmarks.sortedBy { it.pageIndex }.forEach { bm ->
        appendLine("- Página ${bm.pageIndex + 1}: ${bm.label}")
      }
      appendLine()
    }
    val notePages = notesByPage.keys.sorted()
    if (notePages.isNotEmpty()) {
      appendLine("## Notas adhesivas")
      notePages.forEach { page ->
        notesByPage[page].orEmpty().forEach { note ->
          appendLine("- [Pág. ${page + 1}] ${note.content.trim()}")
        }
      }
      appendLine()
    }
    val strokePages = strokesByPage.keys.sorted()
    if (strokePages.isNotEmpty()) {
      appendLine("## Páginas resaltadas (${strokePages.size})")
      strokePages.forEach { page ->
        val count = strokesByPage[page]?.size ?: 0
        appendLine("- Página ${page + 1}: $count trazos")
      }
    }
    if (bookmarks.isEmpty() && notePages.isEmpty() && strokePages.isEmpty()) {
      appendLine("Todavía no hay marcadores, notas ni resaltados guardados en este documento.")
    }
  }.trim()

  private fun escapeCsvCell(text: String): String {
    val cleaned = text.replace("\r\n", "\n").trim()
    return if (cleaned.contains('"') || cleaned.contains(',') || cleaned.contains('\n')) {
      "\"${cleaned.replace("\"", "\"\"")}\""
    } else {
      cleaned
    }
  }

  /**
   * Builds an Anki-compatible UTF-8 CSV (with BOM) from sticky notes, inline text notes, and named bookmarks.
   */
  fun buildAnkiFlashcardsCsv(
    documentTitle: String,
    bookmarks: List<PdfBookmark>,
    notesByPage: Map<Int, List<StickyNote>>,
  ): String {
    val tagBase = documentTitle
      .replace(Regex("[^a-zA-Z0-9]+"), "_")
      .trim('_')
      .take(32)
      .ifEmpty { "LumenPDF" }

    val rows = mutableListOf("Front,Back,Tags")
    val allNotes = notesByPage.values.flatten().sortedWith(compareBy<StickyNote> { it.pageIndex }.thenBy { it.createdAt })
    for (note in allNotes) {
      val raw = note.content.trim()
      if (raw.isEmpty()) continue
      var front = "$documentTitle — Pág. ${note.pageIndex + 1}"
      var back = raw
      val quoteMatch = Regex("^\"([\\s\\S]+?)\"\\s*\\n+([\\s\\S]+)$").find(raw)
      if (quoteMatch != null) {
        front = quoteMatch.groupValues[1].trim()
        back = "${quoteMatch.groupValues[2].trim()} (Pág. ${note.pageIndex + 1})"
      } else if (raw.contains("::")) {
        val idx = raw.indexOf("::")
        front = raw.substring(0, idx).trim()
        back = raw.substring(idx + 2).trim()
      } else if (raw.contains("\n")) {
        val lines = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size >= 2) {
          front = lines.first()
          back = lines.drop(1).joinToString("\n")
        }
      }
      rows.add(
        "${escapeCsvCell(front)},${escapeCsvCell(back)},${escapeCsvCell("LumenPDF $tagBase pag_${note.pageIndex + 1}")}",
      )
    }

    val genericPageRe = Regex("^p[aá]gina\\s+\\d+$", RegexOption.IGNORE_CASE)
    bookmarks.sortedBy { it.pageIndex }.forEach { bm ->
      val label = bm.label.trim()
      if (label.isNotEmpty() && !genericPageRe.matches(label)) {
        rows.add(
          "${escapeCsvCell("$documentTitle: $label")},${escapeCsvCell("Revisar página ${bm.pageIndex + 1}")},${escapeCsvCell("LumenPDF $tagBase marcador")}",
        )
      }
    }
    return "\uFEFF" + rows.joinToString("\n")
  }

  /** Serializes a multi-stroke normalized signature template into a compact string for preferences. */
  fun encodeSignatureTemplate(strokes: List<List<NormalizedPoint>>): String {
    return strokes.filter { it.isNotEmpty() }.joinToString("|") { curve ->
      curve.joinToString(";") { pt ->
        String.format(Locale.US, "%.4f,%.4f", pt.x.coerceIn(0f, 1f), pt.y.coerceIn(0f, 1f))
      }
    }
  }

  fun decodeSignatureTemplate(encoded: String?): List<List<NormalizedPoint>> {
    if (encoded.isNullOrBlank()) return emptyList()
    return encoded.split("|").mapNotNull { curveStr ->
      val pts = curveStr.split(";").mapNotNull { pair ->
        val parts = pair.split(",")
        if (parts.size == 2) {
          val x = parts[0].toFloatOrNull()
          val y = parts[1].toFloatOrNull()
          if (x != null && y != null) NormalizedPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)) else null
        } else {
          null
        }
      }
      pts.takeIf { it.isNotEmpty() }
    }
  }

  fun stampSignatureStrokes(
    templateStrokes: List<List<NormalizedPoint>>,
    centerX: Float,
    centerY: Float,
    documentId: String,
    pageIndex: Int,
    colorArgb: Int = 0xFF111827.toInt(),
    boxWidthNorm: Float = 0.24f,
    boxHeightNorm: Float = 0.085f,
    nowMs: Long = System.currentTimeMillis(),
  ): List<AnnotationStroke> {
    val halfW = boxWidthNorm * 0.5f
    val halfH = boxHeightNorm * 0.5f
    return templateStrokes.mapIndexedNotNull { idx, rawPts ->
      if (rawPts.isEmpty()) return@mapIndexedNotNull null
      val mapped = rawPts.map { p ->
        NormalizedPoint(
          x = (centerX - halfW + p.x * boxWidthNorm).coerceIn(0.005f, 0.995f),
          y = (centerY - halfH + p.y * boxHeightNorm).coerceIn(0.005f, 0.995f),
        )
      }
      AnnotationStroke(
        id = java.util.UUID.randomUUID().toString(),
        documentId = documentId,
        pageIndex = pageIndex,
        tool = AnnotationTool.PEN,
        colorArgb = colorArgb,
        widthNormalized = 0.0032f,
        alpha = 1.0f,
        points = mapped,
        createdAt = nowMs + idx,
      )
    }
  }
}
