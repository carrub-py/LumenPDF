package com.lumenpdf.reader.ui.reader

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.data.LumenDatabaseHelper
import com.lumenpdf.reader.data.LumenRepository
import com.lumenpdf.reader.data.ReaderPreferencesStore
import com.lumenpdf.reader.data.WifiSyncClient
import com.lumenpdf.reader.model.AnnotatedPageSummary
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.ComfortProfile
import com.lumenpdf.reader.model.ContentCropInsets
import com.lumenpdf.reader.model.DockPosition
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.OrientationLock
import com.lumenpdf.reader.model.PageDimension
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.model.ReadingMode
import com.lumenpdf.reader.model.ReadingTheme
import com.lumenpdf.reader.model.SearchResultItem
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.model.TocItem
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.pdf.PdfAnnotationExporter
import com.lumenpdf.reader.pdf.PdfPasswordRequiredException
import com.lumenpdf.reader.pdf.PdfRenderEngine
import com.lumenpdf.reader.pdf.PdfTextAndTocEngine
import com.lumenpdf.reader.pdf.PdfTtsController
import com.lumenpdf.reader.pdf.TtsUiState
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UndoAction {
  data class AddStroke(val stroke: AnnotationStroke) : UndoAction
  data class AddStrokesBatch(val strokes: List<AnnotationStroke>) : UndoAction
  data class RemoveStroke(val stroke: AnnotationStroke) : UndoAction
  data class ClearPage(val pageIndex: Int, val removedStrokes: List<AnnotationStroke>) : UndoAction
}

data class ReaderUiState(
  val document: PdfDocumentRecord? = null,
  val pageCount: Int = 0,
  val currentPage: Int = 0,
  val pageDimensions: Map<Int, PageDimension> = emptyMap(),
  val cropInsets: ContentCropInsets = ContentCropInsets(),
  val isLoading: Boolean = true,
  val needsPassword: Boolean = false,
  val passwordError: String? = null,
  val errorMessage: String? = null,
  val isAnnotationMode: Boolean = false,
  val strokesByPage: Map<Int, List<AnnotationStroke>> = emptyMap(),
  val notesByPage: Map<Int, List<StickyNote>> = emptyMap(),
  val bookmarks: List<PdfBookmark> = emptyList(),
  val annotatedSummaries: List<AnnotatedPageSummary> = emptyList(),
  val tocItems: List<TocItem> = emptyList(),
  val tocLoading: Boolean = false,
  val searchQuery: String = "",
  val isSearching: Boolean = false,
  val searchProgress: Float = 0f,
  val hasSearched: Boolean = false,
  val searchResults: List<SearchResultItem> = emptyList(),
  val jumpReturnPage: Int? = null,
  val viewRotationDegrees: Int = 0,
  val isAutoScrolling: Boolean = false,
  val pomodoroSelectedMinutes: Int = 0,
  val pomodoroRemainingSeconds: Int = 0,
  val pomodoroPaused: Boolean = false,
  val pomodoroModeLabel: String = "Estudio",
  val ttsState: TtsUiState = TtsUiState(),
  val canUndo: Boolean = false,
  val canRedo: Boolean = false,
  val isExporting: Boolean = false,
  val exportProgress: Float = 0f,
  val snackbarMessage: String? = null,
  val preferences: ReaderPreferences = ReaderPreferences(),
) {
  val isCurrentPageBookmarked: Boolean
    get() = bookmarks.any { it.pageIndex == currentPage }

  val effectiveCropScale: Float
    get() = if (preferences.cropMarginsEnabled) cropInsets.horizontalScale else 1f
}

class ReaderViewModel(
  private val appContext: Context,
  private val documentId: String,
  private val repository: LumenRepository,
  private val dbHelper: LumenDatabaseHelper,
  private val preferencesStore: ReaderPreferencesStore,
) : ViewModel() {

  private val _uiState = MutableStateFlow(ReaderUiState(preferences = preferencesStore.state.value))
  val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

  private val _renderEngine = MutableStateFlow<PdfRenderEngine?>(null)
  val renderEngine: StateFlow<PdfRenderEngine?> = _renderEngine.asStateFlow()

  private var textEngine: PdfTextAndTocEngine? = null
  private var ttsController: PdfTtsController? = null

  private val undoStack = ArrayDeque<UndoAction>()
  private val redoStack = ArrayDeque<UndoAction>()
  private var progressSaveJob: Job? = null
  private var searchJob: Job? = null
  private var readingTimeJob: Job? = null
  private var pomodoroJob: Job? = null
  private var jumpReturnDismissJob: Job? = null

  // Request one-shot page navigation from ViewModel (e.g. TTS auto-advance)
  private val _externalJumpEvent = MutableStateFlow<Int?>(null)
  val externalJumpEvent: StateFlow<Int?> = _externalJumpEvent.asStateFlow()

  init {
    viewModelScope.launch {
      preferencesStore.state.collect { prefs ->
        _uiState.update { it.copy(preferences = prefs) }
        ttsController?.setSpeechRate(prefs.ttsSpeechRate)
      }
    }
    loadDocument()
  }

  fun unlockWithPassword(password: String) {
    if (password.isEmpty()) return
    loadDocument(password = password)
  }

  private fun loadDocument(password: String? = null) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, passwordError = null) }
      val doc = repository.getDocumentById(documentId)
      if (doc == null) {
        _uiState.update {
          it.copy(isLoading = false, errorMessage = "No se encontró este PDF en tu biblioteca.")
        }
        return@launch
      }

      val openResult = withContext(Dispatchers.IO) {
        PdfRenderEngine.openDocument(appContext, doc, password = password)
      }
      openResult.onFailure { err ->
        if (err is PdfPasswordRequiredException) {
          _uiState.update {
            it.copy(
              document = doc,
              isLoading = false,
              needsPassword = true,
              passwordError = if (password != null) err.message else null,
            )
          }
        } else {
          _uiState.update {
            it.copy(
              document = doc,
              isLoading = false,
              needsPassword = false,
              errorMessage = err.message ?: "No se pudo abrir el archivo PDF.",
            )
          }
        }
        return@launch
      }

      val engine = openResult.getOrThrow()
      _renderEngine.value?.close()
      _renderEngine.value = engine
      textEngine?.close()
      textEngine = null
      ttsController?.close()
      ttsController = null

      val dims = engine.preloadInitialDimensions(limit = 50)
      val strokes = repository.loadStrokes(documentId)
      val notes = repository.loadNotes(documentId)
      val bookmarks = repository.loadBookmarks(documentId)
      val safePage = doc.currentPage.coerceIn(0, (engine.pageCount - 1).coerceAtLeast(0))
      val effectiveDoc = engine.effectiveDocument(doc).copy(
        pageCount = engine.pageCount,
        currentPage = safePage,
      )

      _uiState.update {
        it.copy(
          document = effectiveDoc,
          pageCount = engine.pageCount,
          currentPage = safePage,
          pageDimensions = dims,
          isLoading = false,
          needsPassword = false,
          passwordError = null,
          strokesByPage = strokes,
          notesByPage = notes,
          bookmarks = bookmarks,
          annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(strokes, notes),
        )
      }
      repository.updateProgress(documentId, safePage, engine.pageCount)

      // Background smart margin detection
      launch {
        val insets = engine.detectDocumentCropInsets()
        _uiState.update { it.copy(cropInsets = insets) }
      }

      // Initialize lazy PDFBox text/TOC engine on effectiveDoc (works on password-unlocked PDFs too!)
      val textAndToc = PdfTextAndTocEngine(appContext, effectiveDoc)
      textEngine = textAndToc
      launch {
        _uiState.update { it.copy(tocLoading = true) }
        val toc = textAndToc.extractTableOfContents()
        _uiState.update { it.copy(tocItems = toc, tocLoading = false) }
      }

      // Initialize offline Text-to-Speech
      val tts = PdfTtsController(appContext) { completedPage ->
        viewModelScope.launch {
          val nextPage = completedPage + 1
          if (nextPage < _uiState.value.pageCount) {
            _externalJumpEvent.value = nextPage
            speakPage(nextPage)
          } else {
            ttsController?.stop()
            _uiState.update { it.copy(snackbarMessage = "Lectura en voz alta finalizada") }
          }
        }
      }
      tts.setSpeechRate(_uiState.value.preferences.ttsSpeechRate)
      ttsController = tts
      launch {
        tts.state.collect { st ->
          _uiState.update { it.copy(ttsState = st) }
          if (st.errorMessage != null) {
            _uiState.update { it.copy(snackbarMessage = st.errorMessage) }
            tts.clearError()
          }
        }
      }

      // Track reading time in 15-second increments while reader is open
      startReadingTimeTracker()
    }
  }

  private fun startReadingTimeTracker() {
    readingTimeJob?.cancel()
    readingTimeJob = viewModelScope.launch {
      while (isActive) {
        delay(15_000L)
        repository.recordReadingSeconds(documentId, 15L)
      }
    }
  }

  fun consumeExternalJumpEvent() {
    _externalJumpEvent.value = null
  }

  fun onPageChanged(newPage: Int) {
    val maxPage = (_uiState.value.pageCount - 1).coerceAtLeast(0)
    val clamped = newPage.coerceIn(0, maxPage)
    if (clamped == _uiState.value.currentPage) return

    _uiState.update { it.copy(currentPage = clamped) }
    progressSaveJob?.cancel()
    progressSaveJob = viewModelScope.launch {
      delay(350L)
      repository.updateProgress(documentId, clamped, _uiState.value.pageCount)
    }
  }

  fun recordJumpOrigin(originPage: Int, destinationPage: Int) {
    if (abs(destinationPage - originPage) < 2) return
    _uiState.update { it.copy(jumpReturnPage = originPage) }
    jumpReturnDismissJob?.cancel()
    jumpReturnDismissJob = viewModelScope.launch {
      delay(8_000L)
      _uiState.update { it.copy(jumpReturnPage = null) }
    }
  }

  fun clearJumpReturn() {
    jumpReturnDismissJob?.cancel()
    _uiState.update { it.copy(jumpReturnPage = null) }
  }

  fun clearSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun rotateView90() {
    _uiState.update { state ->
      val next = AnnotationGeometry.normalizeRotationDegrees(state.viewRotationDegrees + 90)
      state.copy(
        viewRotationDegrees = next,
        snackbarMessage = if (next == 0) "Vista restablecida (0°)" else "Vista rotada ${next}°",
      )
    }
  }

  // --- Full-Text Search ---

  fun onSearchQueryChange(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun clearSearch() {
    searchJob?.cancel()
    _uiState.update {
      it.copy(
        searchQuery = "",
        isSearching = false,
        searchProgress = 0f,
        hasSearched = false,
        searchResults = emptyList(),
      )
    }
  }

  fun executeSearch() {
    val query = _uiState.value.searchQuery.trim()
    val engine = textEngine ?: return
    if (query.length < 2) return
    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      _uiState.update {
        it.copy(isSearching = true, searchProgress = 0.05f, hasSearched = true, searchResults = emptyList())
      }
      val results = engine.search(query) { progress ->
        _uiState.update { it.copy(searchProgress = progress) }
      }
      _uiState.update {
        it.copy(isSearching = false, searchProgress = 1f, searchResults = results)
      }
    }
  }

  // --- Text-to-Speech (Read Aloud) ---

  fun toggleTts() {
    val st = _uiState.value.ttsState
    when {
      st.isSpeaking && !st.isPaused -> ttsController?.pause()
      st.isSpeaking && st.isPaused -> ttsController?.resume()
      else -> speakPage(_uiState.value.currentPage)
    }
  }

  fun speakPage(pageIndex: Int) {
    val engine = textEngine ?: return
    val tts = ttsController ?: return
    viewModelScope.launch {
      val text = engine.extractPageText(pageIndex)
      tts.speakPage(pageIndex, text)
    }
  }

  fun stopTts() {
    ttsController?.stop()
  }

  fun cycleTtsSpeechRate() {
    val rates = listOf(0.85f, 1.0f, 1.25f, 1.5f)
    val current = _uiState.value.preferences.ttsSpeechRate
    val nextIdx = (rates.indexOfFirst { abs(it - current) < 0.08f } + 1) % rates.size
    val nextRate = rates[nextIdx]
    preferencesStore.update { it.copy(ttsSpeechRate = nextRate) }
    ttsController?.setSpeechRate(nextRate)
  }

  // --- Auto-Scroll & Pomodoro ---

  fun toggleAutoScroll() {
    val currentlyOn = _uiState.value.isAutoScrolling
    if (!currentlyOn) {
      // Auto-scroll requires vertical continuous mode and reading mode
      if (_uiState.value.preferences.readingMode != ReadingMode.VERTICAL_SCROLL) {
        preferencesStore.update { it.copy(readingMode = ReadingMode.VERTICAL_SCROLL) }
      }
      _uiState.update { it.copy(isAutoScrolling = true, isAnnotationMode = false) }
    } else {
      _uiState.update { it.copy(isAutoScrolling = false) }
    }
  }

  fun stopAutoScroll() {
    if (_uiState.value.isAutoScrolling) {
      _uiState.update { it.copy(isAutoScrolling = false) }
    }
  }

  fun setAutoScrollSpeed(speed: Float) {
    preferencesStore.update { it.copy(autoScrollSpeedPxPerSec = speed) }
  }

  fun startPomodoroMinutes(minutes: Int, modeLabel: String = "Estudio") {
    pomodoroJob?.cancel()
    if (minutes <= 0) {
      _uiState.update {
        it.copy(
          pomodoroSelectedMinutes = 0,
          pomodoroRemainingSeconds = 0,
          pomodoroPaused = false,
          pomodoroModeLabel = "Estudio",
        )
      }
      return
    }
    _uiState.update {
      it.copy(
        pomodoroSelectedMinutes = minutes,
        pomodoroRemainingSeconds = minutes * 60,
        pomodoroPaused = false,
        pomodoroModeLabel = modeLabel,
        snackbarMessage = "$modeLabel iniciado: $minutes minutos",
      )
    }
    launchPomodoroLoop()
  }

  fun togglePomodoroPause() {
    val paused = !_uiState.value.pomodoroPaused
    _uiState.update { it.copy(pomodoroPaused = paused) }
  }

  private fun launchPomodoroLoop() {
    pomodoroJob?.cancel()
    pomodoroJob = viewModelScope.launch {
      while (isActive) {
        delay(1_000L)
        val st = _uiState.value
        if (st.pomodoroPaused) continue
        val next = st.pomodoroRemainingSeconds - 1
        if (next <= 0) {
          playPomodoroTone()
          val finishedMsg = if (st.pomodoroModeLabel == "Descanso") {
            "¡Fin del descanso! Listo para seguir leyendo."
          } else {
            "¡Sesión Pomodoro completada! Tomate unos minutos para descansar la vista."
          }
          _uiState.update {
            it.copy(
              pomodoroSelectedMinutes = 0,
              pomodoroRemainingSeconds = 0,
              pomodoroPaused = false,
              snackbarMessage = finishedMsg,
            )
          }
          break
        } else {
          _uiState.update { it.copy(pomodoroRemainingSeconds = next) }
        }
      }
    }
  }

  private fun playPomodoroTone() {
    runCatching {
      val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
      android.media.RingtoneManager.getRingtone(appContext, uri)?.play()
    }
  }

  // --- Brightness & Comfort Preferences ---

  fun applyComfortProfile(profile: ComfortProfile) {
    preferencesStore.update { prefs ->
      when (profile) {
        ComfortProfile.DAY -> prefs.copy(
          useSystemBrightness = false,
          customBrightness = 0.75f,
          warmFilterAlpha = 0f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.NORMAL,
        )
        ComfortProfile.WARM -> prefs.copy(
          useSystemBrightness = false,
          customBrightness = 0.55f,
          warmFilterAlpha = 0.16f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.SEPIA,
        )
        ComfortProfile.NIGHT -> prefs.copy(
          useSystemBrightness = false,
          customBrightness = 0.12f,
          warmFilterAlpha = 0.18f,
          extraDimAlpha = 0.24f,
          readingTheme = ReadingTheme.NIGHT,
        )
        ComfortProfile.STUDY -> prefs.copy(
          useSystemBrightness = false,
          customBrightness = 0.80f,
          warmFilterAlpha = 0.06f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.LOW_CONTRAST,
          cropMarginsEnabled = true,
          keepScreenOn = true,
        )
      }
    }
    _uiState.update { it.copy(snackbarMessage = "Perfil \"${profile.label}\" activado") }
  }

  fun setCustomBrightness(value: Float) {
    preferencesStore.update {
      it.copy(
        useSystemBrightness = false,
        customBrightness = AnnotationGeometry.clampWindowBrightness(value),
      )
    }
  }

  fun adjustBrightnessByDelta(delta: Float) {
    val current = _uiState.value.preferences.customBrightness
    setCustomBrightness(current + delta)
  }

  fun setUseSystemBrightness(useSystem: Boolean) {
    preferencesStore.update { it.copy(useSystemBrightness = useSystem) }
  }

  fun setExtraDimAlpha(alpha: Float) {
    preferencesStore.update {
      it.copy(extraDimAlpha = AnnotationGeometry.clampExtraDimAlpha(alpha))
    }
  }

  fun setWarmFilterAlpha(alpha: Float) {
    preferencesStore.update {
      it.copy(warmFilterAlpha = AnnotationGeometry.clampWarmFilterAlpha(alpha))
    }
  }

  fun setReadingTheme(theme: ReadingTheme) {
    preferencesStore.update { it.copy(readingTheme = theme) }
  }

  fun setReadingMode(mode: ReadingMode) {
    if (mode != ReadingMode.VERTICAL_SCROLL) {
      stopAutoScroll()
    }
    preferencesStore.update { it.copy(readingMode = mode) }
  }

  fun setCropMarginsEnabled(enabled: Boolean) {
    preferencesStore.update { it.copy(cropMarginsEnabled = enabled) }
  }

  fun setVolumeKeysPageTurn(enabled: Boolean) {
    preferencesStore.update { it.copy(volumeKeysPageTurn = enabled) }
  }

  fun setKeepScreenOn(enabled: Boolean) {
    preferencesStore.update { it.copy(keepScreenOn = enabled) }
  }

  fun setSwipeBrightnessEnabled(enabled: Boolean) {
    preferencesStore.update { it.copy(swipeBrightnessEnabled = enabled) }
  }

  fun setOrientationLock(lock: OrientationLock) {
    preferencesStore.update { it.copy(orientationLock = lock) }
  }

  fun cycleDockPosition() {
    val next = when (_uiState.value.preferences.dockPosition) {
      DockPosition.BOTTOM -> DockPosition.RIGHT
      DockPosition.RIGHT -> DockPosition.LEFT
      DockPosition.LEFT -> DockPosition.BOTTOM
    }
    preferencesStore.update { it.copy(dockPosition = next) }
  }

  // --- Finger Annotation Tools ---

  fun toggleAnnotationMode() {
    val entering = !_uiState.value.isAnnotationMode
    if (entering) stopAutoScroll()
    _uiState.update { it.copy(isAnnotationMode = entering) }
  }

  fun selectColor(argb: Int) {
    stopAutoScroll()
    preferencesStore.update { prefs ->
      val nextTool = if (prefs.activeTool == AnnotationTool.ERASER) {
        AnnotationTool.HIGHLIGHTER_FREE
      } else {
        prefs.activeTool
      }
      prefs.copy(activeColorArgb = argb, activeTool = nextTool)
    }
    _uiState.update { it.copy(isAnnotationMode = true) }
  }

  fun selectTool(tool: AnnotationTool) {
    stopAutoScroll()
    preferencesStore.update { it.copy(activeTool = tool) }
    _uiState.update { it.copy(isAnnotationMode = true) }
  }

  fun setActiveStrokeWidth(widthNorm: Float) {
    preferencesStore.update { prefs ->
      val usesPenWidth = prefs.activeTool == AnnotationTool.PEN ||
        prefs.activeTool == AnnotationTool.UNDERLINE_STRAIGHT ||
        prefs.activeTool == AnnotationTool.RECTANGLE_BOX
      if (usesPenWidth) {
        prefs.copy(penWidthNorm = widthNorm.coerceIn(0.002f, 0.015f))
      } else {
        prefs.copy(highlighterWidthNorm = widthNorm.coerceIn(0.014f, 0.065f))
      }
    }
  }

  fun cycleHighlighterOpacity() {
    val levels = listOf(0.30f, 0.44f, 0.60f)
    val current = _uiState.value.preferences.highlighterAlpha
    val nextIdx = (levels.indexOfFirst { abs(it - current) < 0.07f } + 1) % levels.size
    preferencesStore.update { it.copy(highlighterAlpha = levels[nextIdx]) }
  }

  fun commitStroke(pageIndex: Int, rawPoints: List<NormalizedPoint>) {
    if (rawPoints.isEmpty()) return
    val prefs = _uiState.value.preferences
    val tool = prefs.activeTool
    if (tool == AnnotationTool.ERASER ||
      tool == AnnotationTool.STICKY_NOTE ||
      tool == AnnotationTool.TEXT_BOX ||
      tool == AnnotationTool.SIGNATURE
    ) return

    val processedPoints = when (tool) {
      AnnotationTool.HIGHLIGHTER_STRAIGHT,
      AnnotationTool.UNDERLINE_STRAIGHT,
      -> {
        if (rawPoints.size >= 2) {
          AnnotationGeometry.snapStraightLine(rawPoints.first(), rawPoints.last())
        } else {
          rawPoints
        }
      }
      AnnotationTool.RECTANGLE_BOX -> {
        if (rawPoints.size >= 2) {
          AnnotationGeometry.normalizeRectPoints(rawPoints.first(), rawPoints.last())
        } else {
          return
        }
      }
      else -> AnnotationGeometry.simplifyPoints(rawPoints)
    }

    val isHighlighter = tool == AnnotationTool.HIGHLIGHTER_FREE ||
      tool == AnnotationTool.HIGHLIGHTER_STRAIGHT
    val isBox = tool == AnnotationTool.RECTANGLE_BOX

    val stroke = AnnotationStroke(
      id = UUID.randomUUID().toString(),
      documentId = documentId,
      pageIndex = pageIndex,
      tool = tool,
      colorArgb = prefs.activeColorArgb,
      widthNormalized = if (isHighlighter) prefs.highlighterWidthNorm else prefs.penWidthNorm,
      alpha = if (isHighlighter || isBox) prefs.highlighterAlpha else 1.0f,
      points = processedPoints,
      createdAt = System.currentTimeMillis(),
    )

    undoStack.addLast(UndoAction.AddStroke(stroke))
    redoStack.clear()
    applyAddStrokeLocally(stroke)

    viewModelScope.launch {
      repository.saveStroke(stroke)
      repository.refreshLibrary()
    }
  }

  fun eraseAtPoint(pageIndex: Int, normX: Float, normY: Float) {
    val pageStrokes = _uiState.value.strokesByPage[pageIndex].orEmpty()
    if (pageStrokes.isEmpty()) return

    val hit = pageStrokes.lastOrNull { stroke ->
      AnnotationGeometry.isPointNearStroke(normX, normY, stroke, eraserRadiusNorm = 0.025f)
    } ?: return

    undoStack.addLast(UndoAction.RemoveStroke(hit))
    redoStack.clear()
    applyRemoveStrokeLocally(hit)

    viewModelScope.launch {
      repository.deleteStroke(hit.id)
      repository.refreshLibrary()
    }
  }

  fun clearPageAnnotations(pageIndex: Int) {
    val existing = _uiState.value.strokesByPage[pageIndex].orEmpty()
    if (existing.isEmpty()) return

    undoStack.addLast(UndoAction.ClearPage(pageIndex, existing))
    redoStack.clear()

    _uiState.update { state ->
      val updatedMap = state.strokesByPage.toMutableMap().apply { remove(pageIndex) }
      state.copy(
        strokesByPage = updatedMap,
        annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(updatedMap, state.notesByPage),
        canUndo = undoStack.isNotEmpty(),
        canRedo = redoStack.isNotEmpty(),
        snackbarMessage = "Se borraron las marcas de la página ${pageIndex + 1}",
      )
    }
    viewModelScope.launch {
      repository.clearPageStrokes(documentId, pageIndex)
      repository.refreshLibrary()
    }
  }

  fun undo() {
    val action = undoStack.removeLastOrNull() ?: return
    redoStack.addLast(action)
    when (action) {
      is UndoAction.AddStroke -> {
        applyRemoveStrokeLocally(action.stroke)
        viewModelScope.launch {
          repository.deleteStroke(action.stroke.id)
          repository.refreshLibrary()
        }
      }
      is UndoAction.AddStrokesBatch -> {
        for (stroke in action.strokes) {
          applyRemoveStrokeLocally(stroke)
        }
        viewModelScope.launch {
          for (stroke in action.strokes) {
            repository.deleteStroke(stroke.id)
          }
          repository.refreshLibrary()
        }
      }
      is UndoAction.RemoveStroke -> {
        applyAddStrokeLocally(action.stroke)
        viewModelScope.launch {
          repository.saveStroke(action.stroke)
          repository.refreshLibrary()
        }
      }
      is UndoAction.ClearPage -> {
        for (stroke in action.removedStrokes) {
          applyAddStrokeLocally(stroke)
        }
        viewModelScope.launch {
          for (stroke in action.removedStrokes) {
            repository.saveStroke(stroke)
          }
          repository.refreshLibrary()
        }
      }
    }
  }

  fun redo() {
    val action = redoStack.removeLastOrNull() ?: return
    undoStack.addLast(action)
    when (action) {
      is UndoAction.AddStroke -> {
        applyAddStrokeLocally(action.stroke)
        viewModelScope.launch {
          repository.saveStroke(action.stroke)
          repository.refreshLibrary()
        }
      }
      is UndoAction.AddStrokesBatch -> {
        for (stroke in action.strokes) {
          applyAddStrokeLocally(stroke)
        }
        viewModelScope.launch {
          for (stroke in action.strokes) {
            repository.saveStroke(stroke)
          }
          repository.refreshLibrary()
        }
      }
      is UndoAction.RemoveStroke -> {
        applyRemoveStrokeLocally(action.stroke)
        viewModelScope.launch {
          repository.deleteStroke(action.stroke.id)
          repository.refreshLibrary()
        }
      }
      is UndoAction.ClearPage -> {
        _uiState.update { state ->
          val updatedMap = state.strokesByPage.toMutableMap().apply { remove(action.pageIndex) }
          state.copy(
            strokesByPage = updatedMap,
            annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(updatedMap, state.notesByPage),
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
          )
        }
        viewModelScope.launch {
          repository.clearPageStrokes(documentId, action.pageIndex)
          repository.refreshLibrary()
        }
      }
    }
  }

  private fun applyAddStrokeLocally(stroke: AnnotationStroke) {
    _uiState.update { state ->
      val updatedMap = state.strokesByPage.toMutableMap()
      val list = updatedMap[stroke.pageIndex].orEmpty() + stroke
      updatedMap[stroke.pageIndex] = list
      state.copy(
        strokesByPage = updatedMap,
        annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(updatedMap, state.notesByPage),
        canUndo = undoStack.isNotEmpty(),
        canRedo = redoStack.isNotEmpty(),
      )
    }
  }

  private fun applyRemoveStrokeLocally(stroke: AnnotationStroke) {
    _uiState.update { state ->
      val updatedMap = state.strokesByPage.toMutableMap()
      val list = updatedMap[stroke.pageIndex].orEmpty().filterNot { it.id == stroke.id }
      if (list.isEmpty()) updatedMap.remove(stroke.pageIndex) else updatedMap[stroke.pageIndex] = list
      state.copy(
        strokesByPage = updatedMap,
        annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(updatedMap, state.notesByPage),
        canUndo = undoStack.isNotEmpty(),
        canRedo = redoStack.isNotEmpty(),
      )
    }
  }

  // --- Saved Handwritten Signature ---

  fun hasSavedSignature(): Boolean =
    AnnotationGeometry.decodeSignatureTemplate(_uiState.value.preferences.savedSignatureJson).isNotEmpty()

  fun saveSignatureTemplate(strokes: List<List<NormalizedPoint>>) {
    val encoded = AnnotationGeometry.encodeSignatureTemplate(strokes)
    preferencesStore.update { it.copy(savedSignatureJson = encoded.ifBlank { null }) }
    _uiState.update { it.copy(snackbarMessage = "Firma guardada. Tocá el PDF en modo Firma para estamparla.") }
  }

  fun deleteSavedSignature() {
    preferencesStore.update { it.copy(savedSignatureJson = null) }
    _uiState.update { it.copy(snackbarMessage = "Firma eliminada") }
  }

  fun stampSavedSignatureAt(pageIndex: Int, normX: Float, normY: Float) {
    val template = AnnotationGeometry.decodeSignatureTemplate(_uiState.value.preferences.savedSignatureJson)
    if (template.isEmpty()) return
    val stamped = AnnotationGeometry.stampSignatureStrokes(
      templateStrokes = template,
      centerX = normX,
      centerY = normY,
      documentId = documentId,
      pageIndex = pageIndex,
    )
    if (stamped.isEmpty()) return
    undoStack.addLast(UndoAction.AddStrokesBatch(stamped))
    redoStack.clear()
    for (s in stamped) applyAddStrokeLocally(s)
    _uiState.update { it.copy(snackbarMessage = "Firma estampada (podés deshacer)") }
    viewModelScope.launch {
      for (s in stamped) repository.saveStroke(s)
      repository.refreshLibrary()
    }
  }

  // --- Sticky Notes & Inline Free Text Boxes ---

  fun saveStickyNote(
    pageIndex: Int,
    normX: Float,
    normY: Float,
    content: String,
    colorArgb: Int,
    existingNoteId: String? = null,
    kind: String = "PIN",
  ) {
    val trimmed = content.trim()
    if (trimmed.isEmpty()) return
    val now = System.currentTimeMillis()
    val existing = existingNoteId?.let { id ->
      _uiState.value.notesByPage[pageIndex].orEmpty().find { it.id == id }
    }
    val note = StickyNote(
      id = existing?.id ?: UUID.randomUUID().toString(),
      documentId = documentId,
      pageIndex = pageIndex,
      normX = existing?.normX ?: normX.coerceIn(0.05f, 0.95f),
      normY = existing?.normY ?: normY.coerceIn(0.05f, 0.95f),
      colorArgb = colorArgb,
      content = trimmed,
      createdAt = existing?.createdAt ?: now,
      updatedAt = now,
      kind = existing?.kind ?: if (kind == "TEXT") "TEXT" else "PIN",
    )

    _uiState.update { state ->
      val updatedMap = state.notesByPage.toMutableMap()
      val list = updatedMap[pageIndex].orEmpty().filterNot { it.id == note.id } + note
      updatedMap[pageIndex] = list
      state.copy(
        notesByPage = updatedMap,
        annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(state.strokesByPage, updatedMap),
      )
    }

    viewModelScope.launch {
      repository.saveNote(note)
      repository.refreshLibrary()
    }
  }

  fun deleteStickyNote(note: StickyNote) {
    _uiState.update { state ->
      val updatedMap = state.notesByPage.toMutableMap()
      val list = updatedMap[note.pageIndex].orEmpty().filterNot { it.id == note.id }
      if (list.isEmpty()) updatedMap.remove(note.pageIndex) else updatedMap[note.pageIndex] = list
      state.copy(
        notesByPage = updatedMap,
        annotatedSummaries = dbHelper.buildAnnotatedPageSummaries(state.strokesByPage, updatedMap),
      )
    }
    viewModelScope.launch {
      repository.deleteNote(note.id)
      repository.refreshLibrary()
    }
  }

  // --- Bookmarks ---

  fun toggleCurrentPageBookmark() {
    val page = _uiState.value.currentPage
    val existing = _uiState.value.bookmarks.find { it.pageIndex == page }
    if (existing != null) {
      _uiState.update { state ->
        state.copy(
          bookmarks = state.bookmarks.filterNot { it.pageIndex == page },
          snackbarMessage = "Marcador quitado de página ${page + 1}",
        )
      }
      viewModelScope.launch {
        repository.deleteBookmark(documentId, page)
        repository.refreshLibrary()
      }
    } else {
      val bm = PdfBookmark(
        id = UUID.randomUUID().toString(),
        documentId = documentId,
        pageIndex = page,
        label = "Página ${page + 1}",
        createdAt = System.currentTimeMillis(),
      )
      _uiState.update { state ->
        state.copy(
          bookmarks = (state.bookmarks + bm).sortedBy { it.pageIndex },
          snackbarMessage = "Página ${page + 1} guardada en marcadores",
        )
      }
      viewModelScope.launch {
        repository.saveBookmark(bm)
        repository.refreshLibrary()
      }
    }
  }

  fun renameBookmark(pageIndex: Int, newLabel: String) {
    val trimmed = newLabel.trim()
    if (trimmed.isEmpty()) return
    _uiState.update { state ->
      state.copy(
        bookmarks = state.bookmarks.map { bm ->
          if (bm.pageIndex == pageIndex) bm.copy(label = trimmed) else bm
        },
      )
    }
    viewModelScope.launch {
      repository.updateBookmarkLabel(documentId, pageIndex, trimmed)
    }
  }

  fun deleteBookmark(pageIndex: Int) {
    _uiState.update { state ->
      state.copy(bookmarks = state.bookmarks.filterNot { it.pageIndex == pageIndex })
    }
    viewModelScope.launch {
      repository.deleteBookmark(documentId, pageIndex)
      repository.refreshLibrary()
    }
  }

  // --- Summaries & Export Annotated PDF ---

  fun buildNotesSummaryText(): String {
    val st = _uiState.value
    return AnnotationGeometry.buildStudyNotesSummaryText(
      documentTitle = st.document?.title ?: "Documento PDF",
      bookmarks = st.bookmarks,
      notesByPage = st.notesByPage,
      strokesByPage = st.strokesByPage,
    )
  }

  fun exportAnkiCsvToUri(destinationUri: Uri) {
    val st = _uiState.value
    if (st.notesByPage.isEmpty() && st.bookmarks.isEmpty()) {
      _uiState.update { it.copy(snackbarMessage = "Agregá primero notas o marcadores para exportar a Anki.") }
      return
    }
    val csv = AnnotationGeometry.buildAnkiFlashcardsCsv(
      documentTitle = st.document?.title ?: "Documento PDF",
      bookmarks = st.bookmarks,
      notesByPage = st.notesByPage,
    )
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) {
        runCatching {
          appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
            out.write(csv.toByteArray(Charsets.UTF_8))
          } ?: throw IllegalStateException("No se pudo guardar el archivo CSV.")
        }
      }
      _uiState.update {
        it.copy(
          snackbarMessage = result.fold(
            onSuccess = { "Flashcards para Anki (.csv) guardadas correctamente" },
            onFailure = { err -> "Error al exportar CSV: ${err.message}" },
          ),
        )
      }
    }
  }

  fun sendCurrentPageToPcViaWifi() {
    val doc = _uiState.value.document ?: return
    val currentPage = _uiState.value.currentPage
    val prefs = _uiState.value.preferences
    val host = prefs.lastWifiHost
    val port = prefs.lastWifiPort
    val pin = prefs.lastWifiPin
    if (host.isNullOrBlank() || pin.isNullOrBlank()) {
      _uiState.update {
        it.copy(snackbarMessage = "Conectá primero tu PC en el botón Wi-Fi de la biblioteca.")
      }
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(snackbarMessage = "Enviando a la PC por Wi-Fi...") }
      repository.updateProgress(doc.id, currentPage, _uiState.value.pageCount)
      repository.uploadDocumentToWifiPeer(host, port, pin, doc)
      val localJson = repository.buildCurrentBackupJson()
      WifiSyncClient.syncBidirectionally(host, port, pin, localJson).onSuccess { ex ->
        repository.applyRemoteBackupJson(ex.mergedBackupJson)
      }
      val handoff = WifiSyncClient.sendHandoffToPc(host, port, pin, doc.title, currentPage)
      _uiState.update {
        it.copy(
          snackbarMessage = handoff.fold(
            onSuccess = { "Abierto en tu PC: ${doc.title} (Pág. ${currentPage + 1})" },
            onFailure = { err -> "Error Wi-Fi con PC: ${err.message}" },
          ),
        )
      }
    }
  }

  fun exportAnnotatedPdfToUri(destinationUri: Uri) {
    val doc = _uiState.value.document ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isExporting = true, exportProgress = 0f) }
      val result = PdfAnnotationExporter.exportToUri(
        context = appContext,
        document = doc,
        strokesByPage = _uiState.value.strokesByPage,
        notesByPage = _uiState.value.notesByPage,
        destinationUri = destinationUri,
        onProgress = { progress ->
          _uiState.update { it.copy(exportProgress = progress) }
        },
      )
      _uiState.update {
        it.copy(
          isExporting = false,
          exportProgress = 0f,
          snackbarMessage = result.fold(
            onSuccess = { "PDF anotado guardado correctamente" },
            onFailure = { err -> "Error al exportar: ${err.message}" },
          ),
        )
      }
    }
  }

  fun exportAndShareAnnotatedPdf(onShareReady: (File) -> Unit) {
    val doc = _uiState.value.document ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isExporting = true, exportProgress = 0f) }
      val result = PdfAnnotationExporter.exportToShareFile(
        context = appContext,
        document = doc,
        strokesByPage = _uiState.value.strokesByPage,
        notesByPage = _uiState.value.notesByPage,
        onProgress = { progress ->
          _uiState.update { it.copy(exportProgress = progress) }
        },
      )
      _uiState.update { it.copy(isExporting = false, exportProgress = 0f) }
      result.onSuccess { file ->
        onShareReady(file)
      }.onFailure { err ->
        _uiState.update { it.copy(snackbarMessage = "Error al preparar PDF: ${err.message}") }
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    readingTimeJob?.cancel()
    pomodoroJob?.cancel()
    searchJob?.cancel()
    ttsController?.close()
    ttsController = null
    textEngine?.close()
    textEngine = null
    _renderEngine.value?.close()
    _renderEngine.value = null
  }

  companion object {
    fun factory(
      appContext: Context,
      documentId: String,
      repository: LumenRepository,
      dbHelper: LumenDatabaseHelper,
      preferencesStore: ReaderPreferencesStore,
    ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ReaderViewModel(
          appContext = appContext,
          documentId = documentId,
          repository = repository,
          dbHelper = dbHelper,
          preferencesStore = preferencesStore,
        ) as T
      }
    }
  }
}
