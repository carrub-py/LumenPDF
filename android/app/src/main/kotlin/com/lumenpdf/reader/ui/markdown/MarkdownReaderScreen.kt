package com.lumenpdf.reader.ui.markdown

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.anki.AnkiRepository
import com.lumenpdf.reader.data.LumenRepository
import com.lumenpdf.reader.data.ReaderPreferencesStore
import com.lumenpdf.reader.data.WifiSyncClient
import com.lumenpdf.reader.markdown.ExtractedMarkdownAnkiCard
import com.lumenpdf.reader.markdown.MarkdownEngine
import com.lumenpdf.reader.markdown.ParsedMarkdownDoc
import com.lumenpdf.reader.model.ComfortProfile
import com.lumenpdf.reader.model.OrientationLock
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.model.ReadingMode
import com.lumenpdf.reader.model.ReadingTheme
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.pdf.PdfTtsController
import com.lumenpdf.reader.pdf.TtsUiState
import com.lumenpdf.reader.ui.reader.BrightnessComfortSheet
import com.lumenpdf.reader.ui.reader.ReaderWindowEffects
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MarkdownReaderUiState(
  val isLoading: Boolean = true,
  val errorMessage: String? = null,
  val document: PdfDocumentRecord? = null,
  val rawMarkdown: String = "",
  val parsed: ParsedMarkdownDoc? = null,
  val currentSection: Int = 0,
  val fontSizePx: Int = 17,
  val preferences: ReaderPreferences = ReaderPreferences(),
  val notes: List<StickyNote> = emptyList(),
  val bookmarks: List<PdfBookmark> = emptyList(),
  val ttsState: TtsUiState = TtsUiState(),
  val isConvertingPdf: Boolean = false,
  val extractedAnkiCards: List<ExtractedMarkdownAnkiCard> = emptyList(),
  val snackbarMessage: String? = null,
)

class MarkdownReaderViewModel(
  private val appContext: Context,
  private val documentId: String,
  private val repository: LumenRepository,
  private val ankiRepository: AnkiRepository,
  private val preferencesStore: ReaderPreferencesStore,
) : ViewModel() {

  private val _uiState = MutableStateFlow(
    MarkdownReaderUiState(preferences = preferencesStore.state.value),
  )
  val uiState: StateFlow<MarkdownReaderUiState> = _uiState.asStateFlow()

  private val _scrollToSectionEvent = MutableStateFlow<Int?>(null)
  val scrollToSectionEvent: StateFlow<Int?> = _scrollToSectionEvent.asStateFlow()

  private var ttsController: PdfTtsController? = null
  private var readingTimeJob: Job? = null
  private var progressSaveJob: Job? = null

  init {
    viewModelScope.launch {
      preferencesStore.state.collect { prefs ->
        _uiState.update { it.copy(preferences = prefs) }
      }
    }
    loadMarkdownDocument()
  }

  private fun loadMarkdownDocument() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val doc = repository.getDocumentById(documentId)
      if (doc == null) {
        _uiState.update {
          it.copy(isLoading = false, errorMessage = "No se encontró este archivo Markdown.")
        }
        return@launch
      }

      runCatching {
        val raw = repository.readMarkdownText(doc)
        val parsed = MarkdownEngine.parse(raw)
        val notesMap = repository.loadNotes(documentId)
        val bms = repository.loadBookmarks(documentId)
        val safeSec = doc.currentPage.coerceIn(0, (parsed.virtualPageCount - 1).coerceAtLeast(0))

        _uiState.update {
          it.copy(
            isLoading = false,
            document = doc.copy(pageCount = parsed.virtualPageCount, currentPage = safeSec),
            rawMarkdown = raw,
            parsed = parsed,
            currentSection = safeSec,
            notes = notesMap.values.flatten().sortedBy { n -> n.createdAt },
            bookmarks = bms,
          )
        }
        repository.updateProgress(documentId, safeSec, parsed.virtualPageCount)
        if (safeSec > 0) {
          _scrollToSectionEvent.value = safeSec
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isLoading = false,
            document = doc,
            errorMessage = err.message ?: "Error leyendo el archivo Markdown.",
          )
        }
        return@launch
      }

      val tts = PdfTtsController(appContext) { finishedIdx ->
        viewModelScope.launch {
          val parsed = _uiState.value.parsed ?: return@launch
          val nextIdx = finishedIdx + 1
          if (nextIdx < parsed.sectionsPlainText.size) {
            jumpToSection(nextIdx)
            ttsController?.speakPage(nextIdx, parsed.sectionsPlainText[nextIdx])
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

  fun consumeScrollEvent() {
    _scrollToSectionEvent.value = null
  }

  fun clearSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun notifyMessage(msg: String) {
    _uiState.update { it.copy(snackbarMessage = msg) }
  }

  fun adjustFontSize(delta: Int) {
    _uiState.update { it.copy(fontSizePx = (it.fontSizePx + delta).coerceIn(13, 28)) }
  }

  fun jumpToSection(sectionIndex: Int) {
    val total = _uiState.value.parsed?.virtualPageCount ?: 1
    val clamped = sectionIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
    onSectionChangedFromScroll(clamped)
    _scrollToSectionEvent.value = clamped
  }

  fun onSectionChangedFromScroll(sectionIndex: Int) {
    val total = _uiState.value.parsed?.virtualPageCount ?: 1
    val clamped = sectionIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
    if (clamped == _uiState.value.currentSection) return
    _uiState.update { it.copy(currentSection = clamped) }
    progressSaveJob?.cancel()
    progressSaveJob = viewModelScope.launch {
      delay(350L)
      repository.updateProgress(documentId, clamped, total)
    }
  }

  fun toggleBookmarkCurrentSection() {
    val st = _uiState.value
    val sec = st.currentSection
    val existing = st.bookmarks.firstOrNull { it.pageIndex == sec }
    viewModelScope.launch {
      if (existing != null) {
        repository.deleteBookmark(documentId, sec)
        val bms = repository.loadBookmarks(documentId)
        _uiState.update {
          it.copy(bookmarks = bms, snackbarMessage = "Marcador eliminado")
        }
      } else {
        val label = st.parsed?.headings?.getOrNull(sec)?.text ?: "Sección ${sec + 1}"
        repository.saveBookmark(
          PdfBookmark(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            pageIndex = sec,
            label = label,
            createdAt = System.currentTimeMillis(),
          ),
        )
        val bms = repository.loadBookmarks(documentId)
        _uiState.update {
          it.copy(bookmarks = bms, snackbarMessage = "Marcador guardado: $label")
        }
      }
    }
  }

  fun addNoteInCurrentSection(content: String) {
    val clean = content.trim()
    if (clean.isEmpty()) return
    val sec = _uiState.value.currentSection
    val now = System.currentTimeMillis()
    val note = StickyNote(
      id = UUID.randomUUID().toString(),
      documentId = documentId,
      pageIndex = sec,
      normX = 0.5f,
      normY = 0.5f,
      colorArgb = LumenMarkerPalette.colors.first().argb,
      content = clean,
      createdAt = now,
      updatedAt = now,
    )
    viewModelScope.launch {
      repository.saveNote(note)
      val notesMap = repository.loadNotes(documentId)
      _uiState.update {
        it.copy(
          notes = notesMap.values.flatten().sortedBy { n -> n.createdAt },
          snackbarMessage = "Nota guardada en esta sección",
        )
      }
    }
  }

  fun deleteNote(noteId: String) {
    viewModelScope.launch {
      repository.deleteNote(noteId)
      val notesMap = repository.loadNotes(documentId)
      _uiState.update {
        it.copy(notes = notesMap.values.flatten().sortedBy { n -> n.createdAt })
      }
    }
  }

  fun toggleTts() {
    val st = _uiState.value
    val parsed = st.parsed ?: return
    when {
      st.ttsState.isSpeaking && !st.ttsState.isPaused -> ttsController?.pause()
      st.ttsState.isSpeaking && st.ttsState.isPaused -> ttsController?.resume()
      else -> {
        val sec = st.currentSection.coerceIn(0, (parsed.sectionsPlainText.size - 1).coerceAtLeast(0))
        val text = parsed.sectionsPlainText.getOrNull(sec) ?: parsed.plainText
        ttsController?.speakPage(sec, text)
      }
    }
  }

  fun stopTts() {
    ttsController?.stop()
  }

  fun prepareAnkiExtraction() {
    val st = _uiState.value
    val cards = MarkdownEngine.extractAnkiCards(st.rawMarkdown, st.document?.title ?: "Apuntes Markdown")
    _uiState.update { it.copy(extractedAnkiCards = cards) }
  }

  fun createAnkiCards(deckName: String, selectedIndices: Set<Int>) {
    val cards = _uiState.value.extractedAnkiCards
    if (selectedIndices.isEmpty() || cards.isEmpty()) return
    val cleanDeck = deckName.trim().ifEmpty { _uiState.value.document?.title ?: "Markdown" }
    viewModelScope.launch {
      var count = 0
      for (idx in selectedIndices.sorted()) {
        val c = cards.getOrNull(idx) ?: continue
        ankiRepository.createManualCard(
          deckName = cleanDeck,
          front = c.front,
          back = c.back,
          tags = c.tags,
          isCloze = c.isCloze,
        )
        count++
      }
      _uiState.update {
        it.copy(snackbarMessage = "¡$count tarjeta(s) enviadas a Anki Studio (mazo \"$cleanDeck\")!")
      }
    }
  }

  fun convertToPdfAndOpen(onOpenPdfDocId: (String) -> Unit) {
    val st = _uiState.value
    val doc = st.document ?: return
    if (st.isConvertingPdf || st.rawMarkdown.isEmpty()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isConvertingPdf = true) }
      val res = repository.convertMarkdownToLibraryPdf(doc, st.rawMarkdown)
      _uiState.update { it.copy(isConvertingPdf = false) }
      res.onSuccess { pdfRecord ->
        onOpenPdfDocId(pdfRecord.id)
      }.onFailure { err ->
        _uiState.update {
          it.copy(snackbarMessage = "Error convirtiendo a PDF: ${err.message}")
        }
      }
    }
  }

  fun sendToPcViaWifi() {
    val st = _uiState.value
    val doc = st.document ?: return
    val prefs = st.preferences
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
      _uiState.update { it.copy(snackbarMessage = "Enviando Markdown a la PC por Wi-Fi…") }
      repository.updateProgress(doc.id, st.currentSection, st.parsed?.virtualPageCount ?: 1)
      repository.uploadDocumentToWifiPeer(host, port, pin, doc)
      val localJson = repository.buildCurrentBackupJson()
      WifiSyncClient.syncBidirectionally(host, port, pin, localJson).onSuccess { ex ->
        repository.applyRemoteBackupJson(ex.mergedBackupJson)
      }
      val handoff = WifiSyncClient.sendHandoffToPc(host, port, pin, doc.title, st.currentSection)
      _uiState.update {
        it.copy(
          snackbarMessage = handoff.fold(
            onSuccess = { "Abierto en tu PC: ${doc.title} (Sec. ${st.currentSection + 1})" },
            onFailure = { err -> "Error Wi-Fi con PC: ${err.message}" },
          ),
        )
      }
    }
  }

  // --- Visual Comfort Preferences ---
  fun applyComfortProfile(profile: ComfortProfile) {
    preferencesStore.update { cur ->
      when (profile) {
        ComfortProfile.DAY -> cur.copy(
          useSystemBrightness = false,
          customBrightness = 0.85f,
          warmFilterAlpha = 0f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.NORMAL,
        )
        ComfortProfile.WARM -> cur.copy(
          useSystemBrightness = false,
          customBrightness = 0.72f,
          warmFilterAlpha = 0.18f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.SEPIA,
        )
        ComfortProfile.NIGHT -> cur.copy(
          useSystemBrightness = false,
          customBrightness = 0.42f,
          warmFilterAlpha = 0.20f,
          extraDimAlpha = 0.22f,
          readingTheme = ReadingTheme.NIGHT,
        )
        ComfortProfile.STUDY -> cur.copy(
          useSystemBrightness = false,
          customBrightness = 0.80f,
          warmFilterAlpha = 0.08f,
          extraDimAlpha = 0f,
          readingTheme = ReadingTheme.LOW_CONTRAST,
        )
      }
    }
  }

  fun updatePreference(transform: (ReaderPreferences) -> ReaderPreferences) {
    preferencesStore.update(transform)
  }

  override fun onCleared() {
    super.onCleared()
    readingTimeJob?.cancel()
    progressSaveJob?.cancel()
    ttsController?.close()
    ttsController = null
  }

  companion object {
    fun factory(
      appContext: Context,
      documentId: String,
      repository: LumenRepository,
      ankiRepository: AnkiRepository,
      preferencesStore: ReaderPreferencesStore,
    ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return MarkdownReaderViewModel(
          appContext = appContext,
          documentId = documentId,
          repository = repository,
          ankiRepository = ankiRepository,
          preferencesStore = preferencesStore,
        ) as T
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkdownReaderScreen(
  viewModel: MarkdownReaderViewModel,
  onNavigateBack: () -> Unit,
  onOpenConvertedPdf: (String) -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val scrollTarget by viewModel.scrollToSectionEvent.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }

  var showTocSheet by remember { mutableStateOf(false) }
  var showNotesSheet by remember { mutableStateOf(false) }
  var showComfortSheet by remember { mutableStateOf(false) }
  var showAnkiSheet by remember { mutableStateOf(false) }
  var showSearchBar by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var showOverflowMenu by remember { mutableStateOf(false) }

  ReaderWindowEffects(preferences = uiState.preferences, immersiveFullscreen = false)

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearSnackbar()
    }
  }

  val parsed = uiState.parsed
  val isBookmarked = uiState.bookmarks.any { it.pageIndex == uiState.currentSection }

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      snackbarHost = { SnackbarHost(snackbarHostState) },
      topBar = {
        Surface(tonalElevation = 2.dp, color = MaterialTheme.colorScheme.surface) {
          Column(modifier = Modifier.statusBarsPadding()) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              IconButton(onClick = onNavigateBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
              }
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
              ) {
                Text(
                  "MD",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.ExtraBold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
              Spacer(Modifier.width(8.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = uiState.document?.title ?: "Markdown",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (parsed != null) {
                  Text(
                    text = "${parsed.wordCount} palabras • ~${parsed.estimatedReadMinutes} min",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              IconButton(onClick = { showTocSheet = true }) {
                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = "Índice")
              }
              IconButton(onClick = { showSearchBar = !showSearchBar }) {
                Icon(Icons.Rounded.Search, contentDescription = "Buscar")
              }
              IconButton(onClick = viewModel::toggleBookmarkCurrentSection) {
                Icon(
                  if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                  contentDescription = "Marcador",
                  tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
              }
              IconButton(onClick = { showComfortSheet = true }) {
                Icon(Icons.Rounded.Brightness6, contentDescription = "Confort visual")
              }

              Box {
                IconButton(onClick = { showOverflowMenu = true }) {
                  Icon(Icons.Rounded.MoreVert, contentDescription = "Más acciones")
                }
                DropdownMenu(
                  expanded = showOverflowMenu,
                  onDismissRequest = { showOverflowMenu = false },
                ) {
                  DropdownMenuItem(
                    text = { Text("Convertir a PDF (subrayar con dedo)") },
                    leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = {
                      showOverflowMenu = false
                      viewModel.convertToPdfAndOpen(onOpenConvertedPdf)
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Generar tarjetas Anki (1 toque)") },
                    leadingIcon = { Icon(Icons.Rounded.Layers, null, tint = MaterialTheme.colorScheme.tertiary) },
                    onClick = {
                      showOverflowMenu = false
                      viewModel.prepareAnkiExtraction()
                      showAnkiSheet = true
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Leer en voz alta (TTS)") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.VolumeUp, null) },
                    onClick = {
                      showOverflowMenu = false
                      viewModel.toggleTts()
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Notas y marcadores (${uiState.notes.size + uiState.bookmarks.size})") },
                    leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) },
                    onClick = {
                      showOverflowMenu = false
                      showNotesSheet = true
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Tamaño letra: A- / A+ (${uiState.fontSizePx}px)") },
                    leadingIcon = { Icon(Icons.Rounded.Add, null) },
                    onClick = {
                      val next = if (uiState.fontSizePx >= 23) -6 else 2
                      viewModel.adjustFontSize(next)
                    },
                  )
                  HorizontalDivider()
                  DropdownMenuItem(
                    text = { Text("Continuar en PC (Wi-Fi)") },
                    leadingIcon = { Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = {
                      showOverflowMenu = false
                      viewModel.sendToPcViaWifi()
                    },
                  )
                }
              }
            }

            if (showSearchBar) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedTextField(
                  value = searchQuery,
                  onValueChange = { searchQuery = it },
                  placeholder = { Text("Buscar en este Markdown…") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                  searchQuery = ""
                  showSearchBar = false
                }) {
                  Icon(Icons.Rounded.Close, contentDescription = "Cerrar búsqueda")
                }
              }
            }

            if (uiState.ttsState.isSpeaking) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                  .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  if (uiState.ttsState.isPaused) "Voz en pausa" else "Leyendo sección ${uiState.currentSection + 1}…",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                )
                Row {
                  IconButton(onClick = viewModel::toggleTts, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Pause, contentDescription = "Pausar/Reanudar", modifier = Modifier.size(18.dp))
                  }
                  IconButton(onClick = viewModel::stopTts, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Detener voz", modifier = Modifier.size(18.dp))
                  }
                }
              }
            }
          }
        }
      },
    ) { innerPadding ->
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .navigationBarsPadding(),
      ) {
        when {
          uiState.isLoading || uiState.isConvertingPdf -> {
            Column(
              modifier = Modifier.align(Alignment.Center),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              CircularProgressIndicator()
              Text(
                if (uiState.isConvertingPdf) "Convirtiendo Markdown a PDF paginado…" else "Cargando Markdown…",
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }

          uiState.errorMessage != null -> {
            Text(
              text = uiState.errorMessage ?: "Error",
              color = MaterialTheme.colorScheme.error,
              modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
          }

          parsed != null -> {
            val htmlDoc = remember(parsed, uiState.preferences.readingTheme) {
              MarkdownEngine.buildWebViewDocument(
                parsed = parsed,
                theme = uiState.preferences.readingTheme,
                fontSizePx = uiState.fontSizePx,
              )
            }

            MarkdownRichWebView(
              html = htmlDoc,
              fontSizePx = uiState.fontSizePx,
              searchQuery = if (showSearchBar) searchQuery else "",
              scrollToSection = scrollTarget,
              onConsumedScroll = viewModel::consumeScrollEvent,
              onSectionChanged = viewModel::onSectionChangedFromScroll,
              onCopyCode = { code ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Código Markdown", code))
                viewModel.notifyMessage("Código copiado al portapapeles")
              },
              onOpenExternalUrl = { url ->
                if (url.startsWith("https://") || url.startsWith("http://")) {
                  runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                  }
                }
              },
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }

    // Eye-Care Warm Blue-Light Filter & Extra Dim Non-Interactive Overlays
    if (uiState.preferences.warmFilterAlpha > 0.01f) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFFFF8C00).copy(alpha = uiState.preferences.warmFilterAlpha)),
      )
    }
    if (uiState.preferences.extraDimAlpha > 0.01f) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = uiState.preferences.extraDimAlpha)),
      )
    }
  }

  // Table of Contents (Índice) Bottom Sheet
  if (showTocSheet && parsed != null) {
    ModalBottomSheet(onDismissRequest = { showTocSheet = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Índice del Markdown (${parsed.headings.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Row {
            Button(
              onClick = {
                showTocSheet = false
                viewModel.convertToPdfAndOpen(onOpenConvertedPdf)
              },
            ) {
              Icon(Icons.Rounded.PictureAsPdf, null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Convertir a PDF")
            }
          }
        }
        Spacer(Modifier.height(10.dp))
        if (parsed.headings.isEmpty()) {
          Text(
            "Este archivo Markdown no tiene encabezados (#, ##).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 20.dp),
          )
        } else {
          LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp)) {
            items(parsed.headings) { h ->
              Surface(
                color = if (h.index == uiState.currentSection) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable {
                    showTocSheet = false
                    viewModel.jumpToSection(h.index)
                  },
              ) {
                Text(
                  text = h.text,
                  style = if (h.level <= 2) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                  fontWeight = if (h.level <= 2) FontWeight.SemiBold else FontWeight.Normal,
                  modifier = Modifier.padding(
                    start = (12 + (h.level - 1) * 14).dp,
                    end = 12.dp,
                    top = 10.dp,
                    bottom = 10.dp,
                  ),
                )
              }
            }
          }
        }
        Spacer(Modifier.height(16.dp))
      }
    }
  }

  // Notes & Bookmarks Sheet
  if (showNotesSheet) {
    var noteDraft by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Notas y marcadores", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = noteDraft,
            onValueChange = { noteDraft = it },
            placeholder = { Text("Agregar nota en esta sección…") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          Button(
            enabled = noteDraft.isNotBlank(),
            onClick = {
              viewModel.addNoteInCurrentSection(noteDraft)
              noteDraft = ""
            },
          ) { Text("Guardar") }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().height(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(uiState.bookmarks, key = { "bm_${it.id}" }) { bm ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.fillMaxWidth().clickable {
                showNotesSheet = false
                viewModel.jumpToSection(bm.pageIndex)
              },
            ) {
              Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(bm.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
              }
            }
          }
          items(uiState.notes, key = { "note_${it.id}" }) { n ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth().clickable {
                showNotesSheet = false
                viewModel.jumpToSection(n.pageIndex)
              },
            ) {
              Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    parsed?.headings?.getOrNull(n.pageIndex)?.text ?: "Sección ${n.pageIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(n.content, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = { viewModel.deleteNote(n.id) }) {
                  Icon(Icons.Rounded.Delete, contentDescription = "Borrar nota")
                }
              }
            }
          }
        }
      }
    }
  }

  // 1-Tap Markdown -> Anki Studio Sheet
  if (showAnkiSheet) {
    val cards = uiState.extractedAnkiCards
    var deckName by remember(uiState.document?.title) { mutableStateOf(uiState.document?.title ?: "Apuntes Markdown") }
    var selectedIndices by remember(cards) { mutableStateOf(cards.indices.toSet()) }

    ModalBottomSheet(onDismissRequest = { showAnkiSheet = false }) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Generar tarjetas Anki desde Markdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
          value = deckName,
          onValueChange = { deckName = it },
          label = { Text("Nombre del mazo en Anki Studio") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        if (cards.isEmpty()) {
          Text(
            "Usá encabezados ## Pregunta con su explicación debajo, líneas Concepto :: Definición, tablas de 2 columnas o huecos {{c1::respuesta}} para extraer tarjetas automáticamente.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
          )
        } else {
          Text(
            "Detectadas ${cards.size} tarjetas (${selectedIndices.size} seleccionadas):",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          LazyColumn(modifier = Modifier.fillMaxWidth().height(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(cards) { idx, c ->
              val isSel = idx in selectedIndices
              Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().clickable {
                  selectedIndices = if (isSel) selectedIndices - idx else selectedIndices + idx
                },
              ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                  Icon(
                    if (isSel) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                  )
                  Spacer(Modifier.width(8.dp))
                  Column {
                    Text(
                      c.front.replace(Regex("<[^>]+>"), " ").trim(),
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.Bold,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      c.back.replace(Regex("<[^>]+>"), " ").trim(),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
          Button(
            enabled = selectedIndices.isNotEmpty(),
            onClick = {
              viewModel.createAnkiCards(deckName, selectedIndices)
              showAnkiSheet = false
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.Layers, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Enviar ${selectedIndices.size} tarjeta(s) a Anki Studio")
          }
        }
        Spacer(Modifier.height(12.dp))
      }
    }
  }

  // Visual Comfort Sheet
  if (showComfortSheet) {
    BrightnessComfortSheet(
      preferences = uiState.preferences,
      isAutoScrolling = false,
      pomodoroMinutesSelected = 25,
      onDismiss = { showComfortSheet = false },
      onApplyProfile = viewModel::applyComfortProfile,
      onBrightnessChange = { v -> viewModel.updatePreference { it.copy(customBrightness = v, useSystemBrightness = false) } },
      onUseSystemBrightnessChange = { u -> viewModel.updatePreference { it.copy(useSystemBrightness = u) } },
      onExtraDimChange = { v -> viewModel.updatePreference { it.copy(extraDimAlpha = v) } },
      onWarmFilterChange = { v -> viewModel.updatePreference { it.copy(warmFilterAlpha = v) } },
      onThemeChange = { t -> viewModel.updatePreference { it.copy(readingTheme = t) } },
      onReadingModeChange = { _: ReadingMode -> },
      onCropMarginsChange = { _: Boolean -> },
      onVolumeKeysChange = { v -> viewModel.updatePreference { it.copy(volumeKeysPageTurn = v) } },
      onKeepScreenOnChange = { k -> viewModel.updatePreference { it.copy(keepScreenOn = k) } },
      onSwipeBrightnessChange = { s -> viewModel.updatePreference { it.copy(swipeBrightnessEnabled = s) } },
      onOrientationLockChange = { o: OrientationLock -> viewModel.updatePreference { it.copy(orientationLock = o) } },
      onToggleAutoScroll = {},
      onAutoScrollSpeedChange = { sp -> viewModel.updatePreference { it.copy(autoScrollSpeedPxPerSec = sp) } },
      onStartPomodoroMinutes = {},
    )
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MarkdownRichWebView(
  html: String,
  fontSizePx: Int,
  searchQuery: String,
  scrollToSection: Int?,
  onConsumedScroll: () -> Unit,
  onSectionChanged: (Int) -> Unit,
  onCopyCode: (String) -> Unit,
  onOpenExternalUrl: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var lastLoadedHtml by remember { mutableStateOf("") }
  var lastFontSize by remember { mutableIntStateOf(fontSizePx) }
  var lastSearch by remember { mutableStateOf("") }
  val currentOnSection by rememberUpdatedState(onSectionChanged)
  val currentOnCopy by rememberUpdatedState(onCopyCode)
  val currentOnExternal by rememberUpdatedState(onOpenExternalUrl)

  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false

        addJavascriptInterface(
          object {
            @JavascriptInterface
            fun onSectionChanged(sec: Int) {
              post { currentOnSection(sec) }
            }

            @JavascriptInterface
            fun copyCode(code: String) {
              post { currentOnCopy(code) }
            }

            @JavascriptInterface
            fun openExternal(url: String) {
              post { currentOnExternal(url) }
            }
          },
          "LumenMarkdownBridge",
        )

        webViewClient = object : WebViewClient() {
          override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val u = request?.url?.toString().orEmpty()
            if (u.startsWith("https://") || u.startsWith("http://")) {
              currentOnExternal(u)
            }
            return true
          }
        }
      }
    },
    update = { webView ->
      if (lastLoadedHtml != html) {
        lastLoadedHtml = html
        lastFontSize = fontSizePx
        webView.loadDataWithBaseURL(
          "https://lumen-markdown.local/",
          html,
          "text/html",
          "UTF-8",
          null,
        )
      } else if (lastFontSize != fontSizePx) {
        lastFontSize = fontSizePx
        webView.evaluateJavascript("lumenSetFontSize($fontSizePx);", null)
      }

      if (lastSearch != searchQuery) {
        lastSearch = searchQuery
        if (searchQuery.trim().length >= 2) {
          webView.findAllAsync(searchQuery.trim())
        } else {
          webView.clearMatches()
        }
      }

      if (scrollToSection != null) {
        webView.evaluateJavascript("lumenScrollToSection($scrollToSection);", null)
        onConsumedScroll()
      }
    },
    onRelease = { webView ->
      runCatching {
        webView.stopLoading()
        webView.removeJavascriptInterface("LumenMarkdownBridge")
        webView.webViewClient = WebViewClient()
        webView.loadUrl("about:blank")
        webView.destroy()
      }
    },
  )
}
