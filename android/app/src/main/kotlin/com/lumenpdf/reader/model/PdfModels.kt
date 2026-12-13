package com.lumenpdf.reader.model

import com.lumenpdf.reader.markdown.MarkdownEngine
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette

enum class ReadingTheme(val label: String) {
  NORMAL("Día"),
  SEPIA("Sepia"),
  NIGHT("Noche"),
  LOW_CONTRAST("Suave"),
}

enum class ReadingMode(val label: String) {
  VERTICAL_SCROLL("Continuo"),
  HORIZONTAL_PAGE("Página"),
  DOUBLE_PAGE("Doble"),
}

enum class OrientationLock(val label: String) {
  AUTO("Auto"),
  PORTRAIT("Vertical"),
  LANDSCAPE("Horizontal"),
}

enum class DockPosition(val label: String) {
  BOTTOM("Abajo"),
  RIGHT("Derecha"),
  LEFT("Izquierda"),
}

enum class ComfortProfile(val label: String) {
  DAY("Día"),
  WARM("Cálida"),
  NIGHT("Noche"),
  STUDY("Estudio"),
}

enum class AnnotationTool(val label: String) {
  HIGHLIGHTER_FREE("Resaltador"),
  HIGHLIGHTER_STRAIGHT("Línea recta"),
  UNDERLINE_STRAIGHT("Subrayar"),
  RECTANGLE_BOX("Recuadro"),
  PEN("Lápiz"),
  ERASER("Borrador"),
  STICKY_NOTE("Nota"),
  TEXT_BOX("Texto"),
  SIGNATURE("Firma"),
}

enum class LibrarySort(val label: String) {
  RECENT("Recientes"),
  TITLE("Nombre A-Z"),
  ADDED("Más nuevos"),
  PROGRESS("Progreso"),
}

data class NormalizedPoint(
  val x: Float,
  val y: Float,
)

data class AnnotationStroke(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val tool: AnnotationTool,
  val colorArgb: Int,
  val widthNormalized: Float,
  val alpha: Float,
  val points: List<NormalizedPoint>,
  val createdAt: Long,
)

data class StickyNote(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val normX: Float,
  val normY: Float,
  val colorArgb: Int,
  val content: String,
  val createdAt: Long,
  val updatedAt: Long,
  val kind: String = "PIN",
)

data class PdfBookmark(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val label: String,
  val createdAt: Long,
)

data class PdfCollection(
  val id: String,
  val name: String,
  val colorArgb: Int,
  val createdAt: Long,
)

data class PdfDocumentRecord(
  val id: String,
  val title: String,
  val sourceUri: String,
  val localCopyPath: String? = null,
  val format: String = "PDF",
  val collectionId: String? = null,
  val pageCount: Int = 0,
  val currentPage: Int = 0,
  val fileSizeBytes: Long = 0L,
  val isFavorite: Boolean = false,
  val addedAt: Long = 0L,
  val lastOpenedAt: Long = 0L,
  val totalReadSeconds: Long = 0L,
  val strokeCount: Int = 0,
  val noteCount: Int = 0,
  val bookmarkCount: Int = 0,
) {
  val isMarkdown: Boolean
    get() = format.equals("MARKDOWN", ignoreCase = true) ||
      MarkdownEngine.isMarkdownFileName(localCopyPath) ||
      MarkdownEngine.isMarkdownFileName(sourceUri)

  val progressFraction: Float
    get() = if (pageCount <= 1) {
      if (pageCount == 1) 1f else 0f
    } else {
      ((currentPage + 1).toFloat() / pageCount.toFloat()).coerceIn(0f, 1f)
    }

  val totalAnnotations: Int
    get() = strokeCount + noteCount
}

data class AnnotatedPageSummary(
  val pageIndex: Int,
  val strokeCount: Int,
  val noteCount: Int,
  val previewColors: List<Int>,
  val firstNoteSnippet: String? = null,
)

data class TocItem(
  val title: String,
  val pageIndex: Int,
  val depth: Int = 0,
)

data class SearchResultItem(
  val pageIndex: Int,
  val snippet: String,
  val matchCount: Int = 1,
)

data class ReadingStatsSummary(
  val todaySeconds: Long = 0L,
  val totalSeconds: Long = 0L,
  val streakDays: Int = 0,
  val totalDocuments: Int = 0,
  val totalAnnotations: Int = 0,
)

data class PageDimension(
  val widthPt: Int,
  val heightPt: Int,
) {
  val aspectRatio: Float
    get() = if (heightPt > 0) widthPt.toFloat() / heightPt.toFloat() else 0.707f
}

data class ContentCropInsets(
  val leftFraction: Float = 0f,
  val topFraction: Float = 0f,
  val rightFraction: Float = 0f,
  val bottomFraction: Float = 0f,
) {
  val horizontalScale: Float
    get() {
      val visibleW = (1f - leftFraction - rightFraction).coerceIn(0.62f, 1f)
      return (1f / visibleW).coerceIn(1f, 1.45f)
    }

  val hasSignificantMargins: Boolean
    get() = leftFraction + rightFraction >= 0.06f
}

data class ReaderPreferences(
  val useSystemBrightness: Boolean = false,
  val customBrightness: Float = 0.65f,
  val extraDimAlpha: Float = 0f,
  val warmFilterAlpha: Float = 0f,
  val readingTheme: ReadingTheme = ReadingTheme.NORMAL,
  val readingMode: ReadingMode = ReadingMode.VERTICAL_SCROLL,
  val keepScreenOn: Boolean = true,
  val swipeBrightnessEnabled: Boolean = true,
  val cropMarginsEnabled: Boolean = false,
  val volumeKeysPageTurn: Boolean = true,
  val orientationLock: OrientationLock = OrientationLock.AUTO,
  val dockPosition: DockPosition = DockPosition.BOTTOM,
  val activeTool: AnnotationTool = AnnotationTool.HIGHLIGHTER_FREE,
  val activeColorArgb: Int = LumenMarkerPalette.colors.first().argb,
  val highlighterWidthNorm: Float = 0.030f,
  val highlighterAlpha: Float = 0.44f,
  val penWidthNorm: Float = 0.0045f,
  val autoScrollSpeedPxPerSec: Float = 75f,
  val ttsSpeechRate: Float = 1.0f,
  val appDarkMode: Boolean? = null,
  val linkedDriveSyncUri: String? = null,
  val linkedDriveSyncName: String? = null,
  val linkedDrivePdfFolderUri: String? = null,
  val linkedDrivePdfFolderName: String? = null,
  val autoSyncOnOpen: Boolean = true,
  val lastDriveSyncAt: Long = 0L,
  val lastDriveSyncSummary: String? = null,
  val lastWifiHost: String? = null,
  val lastWifiPort: Int = 47833,
  val lastWifiPin: String? = null,
  val lastWifiDeviceName: String? = null,
  val savedSignatureJson: String? = null,
)
