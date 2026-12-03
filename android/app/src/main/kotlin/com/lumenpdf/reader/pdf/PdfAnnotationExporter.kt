package com.lumenpdf.reader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.StickyNote
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Exports a PDF with all user finger-highlights, straight underlines, rectangle callout boxes,
 * pen drawings, and sticky-note markers permanently flattened into a new standard PDF file.
 */
object PdfAnnotationExporter {

  suspend fun exportToUri(
    context: Context,
    document: PdfDocumentRecord,
    strokesByPage: Map<Int, List<AnnotationStroke>>,
    notesByPage: Map<Int, List<StickyNote>>,
    destinationUri: Uri,
    onProgress: (Float) -> Unit = {},
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val outStream = context.contentResolver.openOutputStream(destinationUri)
        ?: throw IllegalStateException("No se pudo abrir el destino para guardar el PDF.")
      outStream.use { stream ->
        exportInternal(context, document, strokesByPage, notesByPage, stream, onProgress)
      }
    }
  }

  suspend fun exportToShareFile(
    context: Context,
    document: PdfDocumentRecord,
    strokesByPage: Map<Int, List<AnnotationStroke>>,
    notesByPage: Map<Int, List<StickyNote>>,
    onProgress: (Float) -> Unit = {},
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val dir = File(context.cacheDir, "exports").apply { mkdirs() }
      val safeName = document.title
        .replace(Regex("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ _-]"), "_")
        .trim()
        .ifEmpty { "documento" }
      val outFile = File(dir, "${safeName}_anotado.pdf")
      FileOutputStream(outFile).use { stream ->
        exportInternal(context, document, strokesByPage, notesByPage, stream, onProgress)
      }
      outFile
    }
  }

  private fun openSourceStream(context: Context, document: PdfDocumentRecord): InputStream? {
    document.localCopyPath?.let { path ->
      val f = File(path)
      if (f.exists() && f.canRead()) return FileInputStream(f)
    }
    val uri = Uri.parse(document.sourceUri)
    return when (uri.scheme) {
      "file" -> uri.path?.let { p -> File(p).takeIf { it.exists() }?.let { FileInputStream(it) } }
      else -> context.contentResolver.openInputStream(uri)
    }
  }

  /**
   * Selective vector-preserving export powered by PDFBox (`setupTempFileOnly()`):
   * - Unannotated pages stay 100% untouched (zero rasterization, tiny file size, zero native RAM bloat!).
   * - Annotated pages receive a crisp transparent PNG overlay preserving selectable PDF text underneath!
   */
  private fun exportInternal(
    context: Context,
    document: PdfDocumentRecord,
    strokesByPage: Map<Int, List<AnnotationStroke>>,
    notesByPage: Map<Int, List<StickyNote>>,
    outputStream: OutputStream,
    onProgress: (Float) -> Unit,
  ) {
    runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    val memSetting = MemoryUsageSetting.setupTempFileOnly()
    val localFile = document.localCopyPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() }

    val pdDoc: PDDocument = if (localFile != null) {
      PDDocument.load(localFile, memSetting)
    } else {
      val inStream = openSourceStream(context, document)
        ?: throw IllegalStateException("No se pudo abrir el PDF original.")
      inStream.use { PDDocument.load(it, memSetting) }
    }

    pdDoc.use { doc ->
      val totalPages = doc.numberOfPages.coerceAtLeast(1)
      val isLowHeap = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)) < 260L
      val targetMaxW = if (isLowHeap) 1280f else 1680f

      for (pageIndex in 0 until doc.numberOfPages) {
        val pageStrokes = strokesByPage[pageIndex].orEmpty()
        val pageNotes = notesByPage[pageIndex].orEmpty()
        if (pageStrokes.isNotEmpty() || pageNotes.isNotEmpty()) {
          val pdPage = doc.getPage(pageIndex)
          val box = pdPage.cropBox ?: pdPage.mediaBox
          val rawW = box.width.coerceAtLeast(1f)
          val rawH = box.height.coerceAtLeast(1f)
          val rot = ((pdPage.rotation % 360) + 360) % 360
          val dispW = if (rot == 90 || rot == 270) rawH else rawW
          val dispH = if (rot == 90 || rot == 270) rawW else rawH

          val scale = (targetMaxW / dispW).coerceIn(1.1f, if (isLowHeap) 1.7f else 2.2f)
          val bmpW = (dispW * scale).toInt().coerceAtLeast(1)
          val bmpH = (dispH * scale).toInt().coerceAtLeast(1)

          val overlay = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
          try {
            val bmpCanvas = Canvas(overlay)
            drawStrokesOnAndroidCanvas(bmpCanvas, pageStrokes, bmpW.toFloat(), bmpH.toFloat())
            drawNotesOnAndroidCanvas(bmpCanvas, pageNotes, bmpW.toFloat(), bmpH.toFloat())

            val alignedOverlay = if (rot == 0) {
              overlay
            } else {
              val m = Matrix().apply { postRotate(-rot.toFloat()) }
              Bitmap.createBitmap(overlay, 0, 0, overlay.width, overlay.height, m, true)
            }
            try {
              val pdImage = LosslessFactory.createFromImage(doc, alignedOverlay)
              PDPageContentStream(
                doc,
                pdPage,
                PDPageContentStream.AppendMode.APPEND,
                true,
                true,
              ).use { cs ->
                cs.drawImage(pdImage, box.lowerLeftX, box.lowerLeftY, rawW, rawH)
              }
            } finally {
              if (alignedOverlay !== overlay) {
                alignedOverlay.recycle()
              }
            }
          } finally {
            overlay.recycle()
          }
        }
        onProgress((pageIndex + 1).toFloat() / totalPages.toFloat())
      }
      doc.save(outputStream)
    }
  }

  private fun drawStrokesOnAndroidCanvas(
    canvas: Canvas,
    strokes: List<AnnotationStroke>,
    width: Float,
    height: Float,
  ) {
    for (stroke in strokes) {
      if (stroke.points.isEmpty()) continue

      if (stroke.tool == AnnotationTool.RECTANGLE_BOX && stroke.points.size >= 2) {
        val left = min(stroke.points[0].x, stroke.points[1].x) * width
        val top = min(stroke.points[0].y, stroke.points[1].y) * height
        val right = max(stroke.points[0].x, stroke.points[1].x) * width
        val bottom = max(stroke.points[0].y, stroke.points[1].y) * height
        val rect = RectF(left, top, right, bottom)
        val radius = (width * 0.008f).coerceIn(6f, 16f)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.FILL
          color = stroke.colorArgb
          alpha = ((stroke.alpha * 0.36f) * 255f).toInt().coerceIn(22, 85)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = (stroke.widthNormalized * width).coerceIn(3f, 10f)
          color = stroke.colorArgb
          alpha = 230
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
        continue
      }

      val isHighlighter = stroke.tool == AnnotationTool.HIGHLIGHTER_FREE ||
        stroke.tool == AnnotationTool.HIGHLIGHTER_STRAIGHT

      val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = (stroke.widthNormalized * width).coerceAtLeast(2.5f)
        color = stroke.colorArgb
        if (isHighlighter) {
          alpha = (stroke.alpha * 0.42f * 255f).toInt().coerceIn(36, 115)
        } else {
          alpha = 255
        }
      }

      if (stroke.points.size == 1) {
        val p = stroke.points[0]
        paint.style = Paint.Style.FILL
        canvas.drawCircle(p.x * width, p.y * height, paint.strokeWidth * 0.5f, paint)
      } else {
        val path = Path()
        val first = stroke.points.first()
        path.moveTo(first.x * width, first.y * height)
        for (i in 1 until stroke.points.size) {
          val prev = stroke.points[i - 1]
          val curr = stroke.points[i]
          val midX = ((prev.x + curr.x) * 0.5f) * width
          val midY = ((prev.y + curr.y) * 0.5f) * height
          path.quadTo(prev.x * width, prev.y * height, midX, midY)
        }
        val last = stroke.points.last()
        path.lineTo(last.x * width, last.y * height)
        canvas.drawPath(path, paint)
      }
    }
  }

  private fun drawNotesOnAndroidCanvas(
    canvas: Canvas,
    notes: List<StickyNote>,
    width: Float,
    height: Float,
  ) {
    if (notes.isEmpty()) return
    val pinRadius = (width * 0.016f).coerceIn(14f, 28f)
    val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 3f
      color = Color.WHITE
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#1B1E24")
      textSize = pinRadius * 0.95f
      isFakeBoldText = true
      textAlign = Paint.Align.CENTER
    }
    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.argb(235, 255, 252, 232)
    }
    val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 2f
      color = Color.argb(180, 120, 100, 40)
    }
    val noteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#23262E")
      textSize = (width * 0.015f).coerceIn(14f, 22f)
    }

    var pinIdx = 0
    notes.forEach { note ->
      val cx = note.normX * width
      val cy = note.normY * height

      if (note.kind == "TEXT") {
        val lines = note.content.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.take(8)
        if (lines.isEmpty()) return@forEach
        val inlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.parseColor("#111827")
          textSize = (width * 0.016f).coerceIn(15f, 24f)
        }
        val pad = 10f
        val lineH = inlinePaint.textSize * 1.32f
        val maxW = lines.maxOf { inlinePaint.measureText(it) }
        val boxW = (maxW + pad * 2).coerceAtMost(width - 20f)
        val boxH = lines.size * lineH + pad * 1.6f
        val left = cx.coerceIn(10f, (width - boxW - 10f).coerceAtLeast(10f))
        val top = cy.coerceIn(10f, (height - boxH - 10f).coerceAtLeast(10f))
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.FILL
          color = Color.argb(232, 255, 255, 255)
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = 2.2f
          color = note.colorArgb
        }
        val rect = RectF(left, top, left + boxW, top + boxH)
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
        lines.forEachIndexed { lineIdx, lineText ->
          canvas.drawText(lineText, left + pad, top + pad + inlinePaint.textSize + lineIdx * lineH, inlinePaint)
        }
        return@forEach
      }

      pinIdx += 1
      badgePaint.color = note.colorArgb
      canvas.drawCircle(cx, cy, pinRadius, badgePaint)
      canvas.drawCircle(cx, cy, pinRadius, borderPaint)
      val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
      canvas.drawText("$pinIdx", cx, baseline, textPaint)

      if (note.content.isNotBlank()) {
        val label = note.content.replace("\n", " ").take(64)
        val textWidth = noteTextPaint.measureText(label)
        val pad = 10f
        val boxW = textWidth + pad * 2
        val boxH = noteTextPaint.textSize + pad * 1.8f
        val left = (cx + pinRadius + 6f).coerceAtMost(width - boxW - 12f).coerceAtLeast(12f)
        val top = (cy - boxH / 2f).coerceIn(12f, height - boxH - 12f)
        val rect = RectF(left, top, left + boxW, top + boxH)
        canvas.drawRoundRect(rect, 10f, 10f, boxPaint)
        canvas.drawRoundRect(rect, 10f, 10f, boxBorder)
        canvas.drawText(label, left + pad, top + boxH - pad * 0.85f, noteTextPaint)
      }
    }
  }
}
