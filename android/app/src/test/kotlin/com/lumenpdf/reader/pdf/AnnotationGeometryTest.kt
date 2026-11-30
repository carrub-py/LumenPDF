package com.lumenpdf.reader.pdf

import com.lumenpdf.reader.data.BackupSerializer
import com.lumenpdf.reader.data.UpdateChecker
import com.lumenpdf.reader.data.WifiSyncClient
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.StickyNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationGeometryTest {

  @Test
  fun encodeDecodePoints_roundTripPreservesCoordinates() {
    val input = listOf(
      NormalizedPoint(0.12f, 0.34f),
      NormalizedPoint(0.56f, 0.78f),
      NormalizedPoint(0.99f, 0.01f),
    )
    val bytes = AnnotationGeometry.encodePoints(input)
    val decoded = AnnotationGeometry.decodePoints(bytes)
    assertEquals(input.size, decoded.size)
    for (i in input.indices) {
      assertEquals(input[i].x, decoded[i].x, 1e-5f)
      assertEquals(input[i].y, decoded[i].y, 1e-5f)
    }
  }

  @Test
  fun snapStraightLine_horizontalAndVerticalLock() {
    val h = AnnotationGeometry.snapStraightLine(NormalizedPoint(0.15f, 0.42f), NormalizedPoint(0.82f, 0.47f))
    assertEquals(0.42f, h[1].y, 1e-5f)
    assertEquals(0.82f, h[1].x, 1e-5f)

    val v = AnnotationGeometry.snapStraightLine(NormalizedPoint(0.50f, 0.20f), NormalizedPoint(0.54f, 0.75f))
    assertEquals(0.50f, v[1].x, 1e-5f)
    assertEquals(0.75f, v[1].y, 1e-5f)
  }

  @Test
  fun rectangleBox_normalizesCornersAndHitsBorders() {
    val normalized = AnnotationGeometry.normalizeRectPoints(
      NormalizedPoint(0.70f, 0.65f),
      NormalizedPoint(0.20f, 0.30f),
    )
    assertEquals(0.20f, normalized[0].x, 1e-5f)
    assertEquals(0.30f, normalized[0].y, 1e-5f)
    assertEquals(0.70f, normalized[1].x, 1e-5f)
    assertEquals(0.65f, normalized[1].y, 1e-5f)

    val boxStroke = AnnotationStroke(
      id = "b1",
      documentId = "d1",
      pageIndex = 0,
      tool = AnnotationTool.RECTANGLE_BOX,
      colorArgb = 0xFF40C4FF.toInt(),
      widthNormalized = 0.005f,
      alpha = 0.44f,
      points = normalized,
      createdAt = 1L,
    )
    // Touching top edge should hit; touching center of large box or outside should not
    assertTrue(AnnotationGeometry.isPointNearStroke(0.45f, 0.30f, boxStroke))
    assertFalse(AnnotationGeometry.isPointNearStroke(0.45f, 0.48f, boxStroke))
    assertFalse(AnnotationGeometry.isPointNearStroke(0.95f, 0.95f, boxStroke))
  }

  @Test
  fun simplifyPoints_removesJitterWhileKeepingEndpoints() {
    val noisy = listOf(
      NormalizedPoint(0.10f, 0.10f),
      NormalizedPoint(0.1005f, 0.1005f),
      NormalizedPoint(0.1010f, 0.1010f),
      NormalizedPoint(0.25f, 0.25f),
      NormalizedPoint(0.2505f, 0.2505f),
      NormalizedPoint(0.40f, 0.40f),
    )
    val simplified = AnnotationGeometry.simplifyPoints(noisy, minDistanceNormalized = 0.01f)
    assertEquals(3, simplified.size)
    assertEquals(noisy.first(), simplified.first())
    assertEquals(noisy.last(), simplified.last())
  }

  @Test
  fun isPointNearStroke_detectsDirectHitAndMiss() {
    val stroke = AnnotationStroke(
      id = "s1",
      documentId = "d1",
      pageIndex = 0,
      tool = AnnotationTool.HIGHLIGHTER_STRAIGHT,
      colorArgb = 0xFFFFEB3B.toInt(),
      widthNormalized = 0.03f,
      alpha = 0.45f,
      points = listOf(NormalizedPoint(0.2f, 0.5f), NormalizedPoint(0.8f, 0.5f)),
      createdAt = 1L,
    )
    assertTrue(AnnotationGeometry.isPointNearStroke(0.5f, 0.51f, stroke))
    assertFalse(AnnotationGeometry.isPointNearStroke(0.5f, 0.75f, stroke))
  }

  @Test
  fun comfortClampsAndDurationFormatting_workAsExpected() {
    assertEquals(0.01f, AnnotationGeometry.clampWindowBrightness(-0.5f), 1e-5f)
    assertEquals(1.0f, AnnotationGeometry.clampWindowBrightness(1.8f), 1e-5f)
    assertEquals(0.42f, AnnotationGeometry.clampWarmFilterAlpha(0.9f), 1e-5f)
    assertEquals(0.22f, AnnotationGeometry.clampHighlighterAlpha(0.05f), 1e-5f)

    assertEquals("0 min", AnnotationGeometry.formatReadingDuration(0))
    assertEquals("45 s", AnnotationGeometry.formatReadingDuration(45))
    assertEquals("18 min", AnnotationGeometry.formatReadingDuration(18 * 60))
    assertEquals("2 h 15 m", AnnotationGeometry.formatReadingDuration(2 * 3600 + 15 * 60))
  }

  @Test
  fun computeStreakDays_countsConsecutiveDaysProperly() {
    val days = setOf("2026-11-23", "2026-11-22", "2026-11-21", "2026-11-18")
    assertEquals(3, AnnotationGeometry.computeStreakDays(days, todayKey = "2026-11-23"))
    assertEquals(2, AnnotationGeometry.computeStreakDays(setOf("2026-11-22", "2026-11-21"), todayKey = "2026-11-23"))
    assertEquals(0, AnnotationGeometry.computeStreakDays(setOf("2026-11-10"), todayKey = "2026-11-23"))
  }

  @Test
  fun marginCropDetector_computesSymmetricSafeScale() {
    val insets = MarginCropDetector.computeCropInsetsFromBounds(
      minX = 36,
      minY = 30,
      maxX = 164,
      maxY = 250,
      width = 200,
      height = 280,
    )
    assertTrue(insets.hasSignificantMargins)
    assertTrue(insets.horizontalScale > 1.25f)
    assertTrue(insets.horizontalScale <= 1.45f)
  }

  @Test
  fun ttsChunkSplitter_splitsLongTextCleanly() {
    val longText = List(12) { idx ->
      "Esta es la oración número ${idx + 1} de un libro de prueba para leer en voz alta cómodamente."
    }.joinToString(" ")
    val chunks = PdfTtsController.splitIntoChunks(longText, maxChunkChars = 220)
    assertTrue(chunks.size >= 4)
    assertTrue(chunks.all { it.length <= 220 })
  }

  @Test
  fun backupSerializer_roundTripPreservesCollectionsStrokesNotesAndBookmarks() {
    val col = PdfCollection("c1", "Estudio", 0xFF4F7DF3.toInt(), 100L)
    val doc = PdfDocumentRecord("d1", "Física", "content://fisica", pageCount = 50, currentPage = 12)
    val stroke = AnnotationStroke(
      id = "s1",
      documentId = "d1",
      pageIndex = 3,
      tool = AnnotationTool.UNDERLINE_STRAIGHT,
      colorArgb = 0xFFFF5252.toInt(),
      widthNormalized = 0.005f,
      alpha = 1f,
      points = listOf(NormalizedPoint(0.1f, 0.4f), NormalizedPoint(0.7f, 0.4f)),
      createdAt = 200L,
    )
    val note = StickyNote("n1", "d1", 3, 0.5f, 0.5f, 0xFFFFEB3B.toInt(), "Repasar fórmula", 210L, 210L)
    val bm = PdfBookmark("bm1", "d1", 12, "Parcial", 220L)

    val payload = BackupSerializer.buildPayload(
      collections = listOf(col),
      documents = listOf(doc),
      strokes = listOf(stroke),
      notes = listOf(note),
      bookmarks = listOf(bm),
      readingDays = mapOf("2026-11-23" to 900L),
      nowMs = 999L,
    )
    val json = BackupSerializer.encode(payload)
    val decoded = BackupSerializer.decode(json)

    assertEquals(1, decoded.collections.size)
    assertEquals("Estudio", decoded.collections[0].name)
    assertEquals(1, decoded.strokes.size)
    assertEquals("UNDERLINE_STRAIGHT", decoded.strokes[0].tool)
    assertEquals(1, decoded.notes.size)
    assertEquals("Repasar fórmula", decoded.notes[0].content)
    assertEquals(900L, decoded.readingDays["2026-11-23"])

    val summary = AnnotationGeometry.buildStudyNotesSummaryText(
      documentTitle = doc.title,
      bookmarks = listOf(bm),
      notesByPage = mapOf(3 to listOf(note)),
      strokesByPage = mapOf(3 to listOf(stroke)),
    )
    assertTrue(summary.contains("Parcial"))
    assertTrue(summary.contains("Repasar fórmula"))
  }

  @Test
  fun rotationTransforms_roundTripAllQuadrants() {
    val pt = NormalizedPoint(0.24f, 0.73f)
    for (deg in listOf(0, 90, 180, 270)) {
      val viewed = AnnotationGeometry.rotatePointPageToView(pt, deg)
      val back = AnnotationGeometry.rotatePointViewToPage(viewed, deg)
      assertEquals(pt.x, back.x, 1e-5f)
      assertEquals(pt.y, back.y, 1e-5f)
    }
    val corner90 = AnnotationGeometry.rotatePointPageToView(NormalizedPoint(0f, 0f), 90)
    assertEquals(1f, corner90.x, 1e-5f)
    assertEquals(0f, corner90.y, 1e-5f)
  }

  @Test
  fun ankiCsvSignatureAndWifiParsers_workCorrectly() {
    assertTrue(UpdateChecker.compareSemver("2.4.0", "2.3.0") > 0)
    assertEquals(0, UpdateChecker.compareSemver("v2.4.0", "2.4.0"))
    assertTrue(UpdateChecker.compareSemver("2.3.9", "2.4.0") < 0)

    val peer = WifiSyncClient.parsePeerPacket(
      """{"app":"LumenPDF","deviceName":"PC-ESTUDIO","ip":"192.168.1.50","port":47833,"activeDocTitle":"Física","activeDocPage":9,"docCount":5}""",
      fallbackIp = "192.168.1.99",
    )
    assertEquals("PC-ESTUDIO", peer?.deviceName)
    assertEquals("192.168.1.50", peer?.ip)
    assertEquals("Física", peer?.activeDocTitle)
    assertEquals(9, peer?.activeDocPage)

    val notes = mapOf(
      2 to listOf(
        StickyNote("n1", "d1", 2, 0.5f, 0.5f, 0xFFFFEB3B.toInt(), "Fuerza :: Masa por aceleración", 1L, 1L, kind = "PIN"),
      ),
    )
    val csv = AnnotationGeometry.buildAnkiFlashcardsCsv(
      documentTitle = "Física I",
      bookmarks = listOf(PdfBookmark("b1", "d1", 4, "Leyes de Newton", 1L)),
      notesByPage = notes,
    )
    assertTrue(csv.startsWith("\uFEFFFront,Back,Tags"))
    assertTrue(csv.contains("Fuerza,Masa por aceleración"))
    assertTrue(csv.contains("Leyes de Newton"))

    val curves = listOf(listOf(NormalizedPoint(0f, 0.5f), NormalizedPoint(1f, 0.5f)))
    val encoded = AnnotationGeometry.encodeSignatureTemplate(curves)
    val decoded = AnnotationGeometry.decodeSignatureTemplate(encoded)
    assertEquals(1, decoded.size)
    assertEquals(2, decoded[0].size)

    val stamped = AnnotationGeometry.stampSignatureStrokes(decoded, 0.5f, 0.8f, "d1", 0)
    assertEquals(1, stamped.size)
    assertEquals(AnnotationTool.PEN, stamped[0].tool)
    assertEquals(0.38f, stamped[0].points[0].x, 0.01f)
    assertEquals(0.62f, stamped[0].points[1].x, 0.01f)
  }
}
