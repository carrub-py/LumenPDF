package com.lumenpdf.reader.ui.reader

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumenpdf.reader.MainActivity
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.DockPosition
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.ReadingMode
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.pdf.PdfColorFilters
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class NoteDraft(
  val pageIndex: Int,
  val normX: Float,
  val normY: Float,
  val existingNote: StickyNote? = null,
  val kind: String = "PIN",
)

private data class SignatureSpot(
  val pageIndex: Int,
  val normX: Float,
  val normY: Float,
)

@Composable
fun ReaderScreen(
  viewModel: ReaderViewModel,
  onNavigateBack: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val renderEngine by viewModel.renderEngine.collectAsStateWithLifecycle()
  val externalJump by viewModel.externalJumpEvent.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var showChrome by remember { mutableStateOf(true) }
  var showComfortSheet by remember { mutableStateOf(false) }
  var showPomodoroDialog by remember { mutableStateOf(false) }
  var showOverviewSheet by remember { mutableStateOf(false) }
  var showSearchSheet by remember { mutableStateOf(false) }
  var showExportMenu by remember { mutableStateOf(false) }
  var showJumpDialog by remember { mutableStateOf(false) }
  var showClearConfirm by remember { mutableStateOf(false) }
  var showSignatureDialog by remember { mutableStateOf(false) }
  var pendingSignatureSpot by remember { mutableStateOf<SignatureSpot?>(null) }
  var activeNoteDraft by remember { mutableStateOf<NoteDraft?>(null) }

  var showBrightnessHud by remember { mutableStateOf(false) }
  var brightnessHudVersion by remember { mutableIntStateOf(0) }

  var zoomScale by remember { mutableFloatStateOf(1f) }
  var panOffset by remember { mutableStateOf(Offset.Zero) }

  val saveAnnotatedLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/pdf"),
  ) { uri ->
    if (uri != null) {
      viewModel.exportAnnotatedPdfToUri(uri)
    }
  }

  val saveAnkiLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/csv"),
  ) { uri ->
    if (uri != null) {
      viewModel.exportAnkiCsvToUri(uri)
    }
  }

  ReaderWindowEffects(
    preferences = uiState.preferences,
    immersiveFullscreen = !showChrome && !uiState.isAnnotationMode,
  )

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearSnackbar()
  }

  LaunchedEffect(brightnessHudVersion) {
    if (brightnessHudVersion > 0) {
      showBrightnessHud = true
      delay(1300L)
      showBrightnessHud = false
    }
  }

  val prefs = uiState.preferences
  val canvasBg = PdfColorFilters.readerCanvasBackground(prefs.readingTheme)

  val verticalListState = rememberLazyListState()
  val spreadCount = remember(uiState.pageCount, prefs.readingMode) {
    when {
      uiState.pageCount <= 0 -> 1
      prefs.readingMode == ReadingMode.DOUBLE_PAGE -> (uiState.pageCount + 1) / 2
      else -> uiState.pageCount
    }
  }
  val pagerState = rememberPagerState(initialPage = 0, pageCount = { spreadCount })

  var didInitialScroll by remember { mutableStateOf(false) }
  LaunchedEffect(uiState.isLoading, uiState.pageCount, prefs.readingMode) {
    if (!uiState.isLoading && uiState.pageCount > 0) {
      val target = uiState.currentPage.coerceIn(0, uiState.pageCount - 1)
      if (!didInitialScroll) {
        didInitialScroll = true
      }
      when (prefs.readingMode) {
        ReadingMode.VERTICAL_SCROLL -> verticalListState.scrollToItem(target)
        ReadingMode.HORIZONTAL_PAGE -> pagerState.scrollToPage(target)
        ReadingMode.DOUBLE_PAGE -> pagerState.scrollToPage(target / 2)
      }
    }
  }

  fun jumpToPage(targetPage: Int, recordReturnOrigin: Boolean = false) {
    val maxIdx = (uiState.pageCount - 1).coerceAtLeast(0)
    val safe = targetPage.coerceIn(0, maxIdx)
    if (recordReturnOrigin) {
      viewModel.recordJumpOrigin(uiState.currentPage, safe)
    }
    viewModel.onPageChanged(safe)
    scope.launch {
      when (prefs.readingMode) {
        ReadingMode.VERTICAL_SCROLL -> verticalListState.scrollToItem(safe)
        ReadingMode.HORIZONTAL_PAGE -> pagerState.scrollToPage(safe)
        ReadingMode.DOUBLE_PAGE -> pagerState.scrollToPage(safe / 2)
      }
    }
  }

  // Handle ViewModel-requested page jumps (e.g. TTS auto-advancing to next page)
  LaunchedEffect(externalJump) {
    val target = externalJump ?: return@LaunchedEffect
    jumpToPage(target, recordReturnOrigin = false)
    viewModel.consumeExternalJumpEvent()
  }

  // Smooth frame-synchronized Auto-Scroll loop (vertical mode)
  val latestAutoScrollSpeed by rememberUpdatedState(prefs.autoScrollSpeedPxPerSec)
  LaunchedEffect(uiState.isAutoScrolling, prefs.readingMode) {
    if (!uiState.isAutoScrolling || prefs.readingMode != ReadingMode.VERTICAL_SCROLL) return@LaunchedEffect
    var lastFrameNanos = withFrameNanos { it }
    while (isActive) {
      val nowNanos = withFrameNanos { it }
      val dtSec = ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
      lastFrameNanos = nowNanos
      val deltaPx = latestAutoScrollSpeed * dtSec
      val consumed = verticalListState.dispatchRawDelta(deltaPx)
      if (abs(consumed) < 0.01f && !verticalListState.canScrollForward) {
        viewModel.stopAutoScroll()
        break
      }
    }
  }

  // Register Redmi Pad hardware Volume Up/Down page turning (automatically yields while TTS plays!)
  val latestCurrentPage by rememberUpdatedState(uiState.currentPage)
  val latestPageCount by rememberUpdatedState(uiState.pageCount)
  val latestReadingMode by rememberUpdatedState(prefs.readingMode)
  val latestVolumeTurnEnabled by rememberUpdatedState(prefs.volumeKeysPageTurn)
  val latestTtsSpeaking by rememberUpdatedState(uiState.ttsState.isSpeaking)

  DisposableEffect(context) {
    val activity = context.findActivity() as? MainActivity
    if (activity != null) {
      activity.volumeKeyPageTurnHandler = { direction ->
        if (!latestVolumeTurnEnabled || latestTtsSpeaking || latestPageCount <= 1) {
          false
        } else {
          val step = if (latestReadingMode == ReadingMode.DOUBLE_PAGE) 2 else 1
          val next = (latestCurrentPage + direction * step).coerceIn(0, latestPageCount - 1)
          jumpToPage(next, recordReturnOrigin = false)
          true
        }
      }
    }
    onDispose {
      if (activity != null) {
        activity.volumeKeyPageTurnHandler = null
      }
    }
  }

  // Track visible page in Vertical Scroll mode
  LaunchedEffect(verticalListState, prefs.readingMode, uiState.pageCount) {
    if (prefs.readingMode != ReadingMode.VERTICAL_SCROLL || uiState.pageCount <= 0) return@LaunchedEffect
    snapshotFlow {
      val info = verticalListState.layoutInfo
      val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
      info.visibleItemsInfo.minByOrNull { item ->
        abs((item.offset + item.size / 2) - viewportCenter)
      }?.index ?: verticalListState.firstVisibleItemIndex
    }
      .distinctUntilChanged()
      .collect { pageIdx ->
        viewModel.onPageChanged(pageIdx)
      }
  }

  // Track current page in Horizontal / Double Page mode
  LaunchedEffect(pagerState, prefs.readingMode, uiState.pageCount) {
    if (prefs.readingMode == ReadingMode.VERTICAL_SCROLL || uiState.pageCount <= 0) return@LaunchedEffect
    snapshotFlow { pagerState.currentPage }
      .distinctUntilChanged()
      .collect { pagerIdx ->
        val pageIdx = if (prefs.readingMode == ReadingMode.DOUBLE_PAGE) pagerIdx * 2 else pagerIdx
        viewModel.onPageChanged(pageIdx)
      }
  }

  val activeStrokeWidthNorm = when (prefs.activeTool) {
    AnnotationTool.PEN,
    AnnotationTool.UNDERLINE_STRAIGHT,
    AnnotationTool.RECTANGLE_BOX,
    -> prefs.penWidthNorm
    else -> prefs.highlighterWidthNorm
  }

  val latestIsAnnotating by rememberUpdatedState(uiState.isAnnotationMode)

  fun shareNotesSummaryText() {
    val text = viewModel.buildNotesSummaryText()
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, "Resumen de ${uiState.document?.title ?: "PDF"}")
      putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Compartir resumen de notas"))
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    containerColor = canvasBg,
  ) { _ ->
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .background(canvasBg),
    ) {
      val isCompactPhone = maxWidth < 600.dp
      when {
        uiState.isLoading -> {
          Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              CircularProgressIndicator()
              Spacer(Modifier.height(12.dp))
              Text("Abriendo PDF...", style = MaterialTheme.typography.bodyMedium)
            }
          }
        }

        uiState.needsPassword -> {
          var pwd by remember { mutableStateOf("") }
          Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.surface,
              tonalElevation = 6.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(22.dp),
              ) {
                Icon(
                  Icons.Rounded.Lock,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(36.dp),
                )
                Text("PDF protegido con contraseña", style = MaterialTheme.typography.titleMedium)
                Text(
                  text = uiState.document?.title.orEmpty(),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                  value = pwd,
                  onValueChange = { pwd = it },
                  label = { Text("Contraseña") },
                  visualTransformation = PasswordVisualTransformation(),
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                uiState.passwordError?.let { err ->
                  Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  TextButton(onClick = onNavigateBack) { Text("Volver") }
                  Button(
                    onClick = { viewModel.unlockWithPassword(pwd) },
                    enabled = pwd.isNotEmpty(),
                  ) { Text("Desbloquear PDF") }
                }
              }
            }
          }
        }

        uiState.errorMessage != null -> {
          Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = uiState.errorMessage!!,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
              )
              Spacer(Modifier.height(16.dp))
              Button(onClick = onNavigateBack) { Text("Volver a la biblioteca") }
            }
          }
        }

        renderEngine != null -> {
          val engine = renderEngine!!

          BoxWithConstraints(
            modifier = Modifier
              .fillMaxSize()
              .pointerInput(Unit) {
                detectTapGestures(
                  onTap = {
                    if (!latestIsAnnotating) {
                      showChrome = !showChrome
                    }
                  },
                  onDoubleTap = {
                    if (!latestIsAnnotating) {
                      if (zoomScale > 1.15f) {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                      } else {
                        zoomScale = 2.2f
                      }
                    }
                  },
                )
              }
              .pointerInput(Unit) {
                awaitEachGesture {
                  awaitFirstDown(requireUnconsumed = false)
                  do {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    val isMultiTouch = pressedCount >= 2
                    val allowSingleFingerPan = pressedCount == 1 && !latestIsAnnotating && zoomScale > 1.03f

                    if (isMultiTouch || allowSingleFingerPan) {
                      val zoomChange = if (isMultiTouch) event.calculateZoom() else 1f
                      val panChange = event.calculatePan()

                      val newScale = (zoomScale * zoomChange).coerceIn(1f, 4.5f)
                      if (newScale <= 1.02f) {
                        if (isMultiTouch && latestIsAnnotating &&
                          latestReadingMode == ReadingMode.VERTICAL_SCROLL &&
                          abs(panChange.y) > 0.5f
                        ) {
                          verticalListState.dispatchRawDelta(-panChange.y)
                        }
                        zoomScale = 1f
                        panOffset = Offset.Zero
                      } else {
                        zoomScale = newScale
                        val maxPanX = size.width * (newScale - 1f) * 0.55f
                        val maxPanY = size.height * (newScale - 1f) * 0.55f
                        panOffset = Offset(
                          x = (panOffset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                          y = (panOffset.y + panChange.y).coerceIn(-maxPanY, maxPanY),
                        )
                      }

                      if (isMultiTouch || zoomScale > 1.03f) {
                        event.changes.forEach { change ->
                          if (change.pressed) change.consume()
                        }
                      }
                    }
                  } while (event.changes.any { it.pressed })
                }
              },
          ) {
            val isWideScreen = maxWidth >= 720.dp
            val horizontalPad = when {
              isWideScreen -> 48.dp
              isCompactPhone -> 6.dp
              else -> 14.dp
            }

            Box(
              modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                  scaleX = zoomScale
                  scaleY = zoomScale
                  translationX = panOffset.x
                  translationY = panOffset.y
                },
            ) {
              when (prefs.readingMode) {
                ReadingMode.VERTICAL_SCROLL -> {
                  LazyColumn(
                    state = verticalListState,
                    userScrollEnabled = !uiState.isAnnotationMode && zoomScale <= 1.03f,
                    contentPadding = PaddingValues(
                      top = 86.dp,
                      bottom = if (uiState.isAnnotationMode) 172.dp else 124.dp,
                      start = horizontalPad,
                      end = horizontalPad,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize(),
                  ) {
                    items(uiState.pageCount, key = { it }) { pageIdx ->
                      PdfPageView(
                        engine = engine,
                        pageIndex = pageIdx,
                        dimension = uiState.pageDimensions[pageIdx],
                        zoomScale = zoomScale,
                        marginCropScale = uiState.effectiveCropScale,
                        rotationDegrees = uiState.viewRotationDegrees,
                        readingTheme = prefs.readingTheme,
                        isAnnotationMode = uiState.isAnnotationMode,
                        activeTool = prefs.activeTool,
                        activeColorArgb = prefs.activeColorArgb,
                        activeStrokeWidthNorm = activeStrokeWidthNorm,
                        activeHighlighterAlpha = prefs.highlighterAlpha,
                        strokes = uiState.strokesByPage[pageIdx].orEmpty(),
                        notes = uiState.notesByPage[pageIdx].orEmpty(),
                        onCommitStroke = { pts -> viewModel.commitStroke(pageIdx, pts) },
                        onEraseAt = { nx, ny -> viewModel.eraseAtPoint(pageIdx, nx, ny) },
                        onTapNewNote = { nx, ny, kind ->
                          activeNoteDraft = NoteDraft(pageIdx, nx, ny, existingNote = null, kind = kind)
                        },
                        onTapSignature = { nx, ny ->
                          if (viewModel.hasSavedSignature()) {
                            viewModel.stampSavedSignatureAt(pageIdx, nx, ny)
                          } else {
                            pendingSignatureSpot = SignatureSpot(pageIdx, nx, ny)
                            showSignatureDialog = true
                          }
                        },
                        onClickNote = { note ->
                          activeNoteDraft = NoteDraft(note.pageIndex, note.normX, note.normY, existingNote = note, kind = note.kind)
                        },
                        modifier = Modifier.fillMaxWidth(),
                      )
                    }
                  }
                }

                ReadingMode.HORIZONTAL_PAGE -> {
                  HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !uiState.isAnnotationMode && zoomScale <= 1.03f,
                    modifier = Modifier.fillMaxSize(),
                  ) { pageIdx ->
                    Box(
                      contentAlignment = Alignment.Center,
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(
                          top = 74.dp,
                          bottom = if (uiState.isAnnotationMode) 156.dp else 108.dp,
                          start = horizontalPad,
                          end = horizontalPad,
                        ),
                    ) {
                      PdfPageView(
                        engine = engine,
                        pageIndex = pageIdx,
                        dimension = uiState.pageDimensions[pageIdx],
                        zoomScale = zoomScale,
                        marginCropScale = uiState.effectiveCropScale,
                        rotationDegrees = uiState.viewRotationDegrees,
                        readingTheme = prefs.readingTheme,
                        isAnnotationMode = uiState.isAnnotationMode,
                        activeTool = prefs.activeTool,
                        activeColorArgb = prefs.activeColorArgb,
                        activeStrokeWidthNorm = activeStrokeWidthNorm,
                        activeHighlighterAlpha = prefs.highlighterAlpha,
                        strokes = uiState.strokesByPage[pageIdx].orEmpty(),
                        notes = uiState.notesByPage[pageIdx].orEmpty(),
                        onCommitStroke = { pts -> viewModel.commitStroke(pageIdx, pts) },
                        onEraseAt = { nx, ny -> viewModel.eraseAtPoint(pageIdx, nx, ny) },
                        onTapNewNote = { nx, ny, kind ->
                          activeNoteDraft = NoteDraft(pageIdx, nx, ny, existingNote = null, kind = kind)
                        },
                        onTapSignature = { nx, ny ->
                          if (viewModel.hasSavedSignature()) {
                            viewModel.stampSavedSignatureAt(pageIdx, nx, ny)
                          } else {
                            pendingSignatureSpot = SignatureSpot(pageIdx, nx, ny)
                            showSignatureDialog = true
                          }
                        },
                        onClickNote = { note ->
                          activeNoteDraft = NoteDraft(note.pageIndex, note.normX, note.normY, existingNote = note, kind = note.kind)
                        },
                        modifier = Modifier.fillMaxHeight(),
                      )
                    }
                  }
                }

                ReadingMode.DOUBLE_PAGE -> {
                  HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !uiState.isAnnotationMode && zoomScale <= 1.03f,
                    modifier = Modifier.fillMaxSize(),
                  ) { spreadIdx ->
                    val leftPage = spreadIdx * 2
                    val rightPage = leftPage + 1
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(
                          top = 74.dp,
                          bottom = if (uiState.isAnnotationMode) 156.dp else 108.dp,
                          start = 16.dp,
                          end = 16.dp,
                        ),
                    ) {
                      PdfPageView(
                        engine = engine,
                        pageIndex = leftPage,
                        dimension = uiState.pageDimensions[leftPage],
                        zoomScale = zoomScale,
                        marginCropScale = uiState.effectiveCropScale,
                        rotationDegrees = uiState.viewRotationDegrees,
                        readingTheme = prefs.readingTheme,
                        isAnnotationMode = uiState.isAnnotationMode,
                        activeTool = prefs.activeTool,
                        activeColorArgb = prefs.activeColorArgb,
                        activeStrokeWidthNorm = activeStrokeWidthNorm,
                        activeHighlighterAlpha = prefs.highlighterAlpha,
                        strokes = uiState.strokesByPage[leftPage].orEmpty(),
                        notes = uiState.notesByPage[leftPage].orEmpty(),
                        onCommitStroke = { pts -> viewModel.commitStroke(leftPage, pts) },
                        onEraseAt = { nx, ny -> viewModel.eraseAtPoint(leftPage, nx, ny) },
                        onTapNewNote = { nx, ny, kind ->
                          activeNoteDraft = NoteDraft(leftPage, nx, ny, existingNote = null, kind = kind)
                        },
                        onTapSignature = { nx, ny ->
                          if (viewModel.hasSavedSignature()) {
                            viewModel.stampSavedSignatureAt(leftPage, nx, ny)
                          } else {
                            pendingSignatureSpot = SignatureSpot(leftPage, nx, ny)
                            showSignatureDialog = true
                          }
                        },
                        onClickNote = { note ->
                          activeNoteDraft = NoteDraft(note.pageIndex, note.normX, note.normY, existingNote = note, kind = note.kind)
                        },
                        modifier = Modifier.weight(1f),
                      )

                      if (rightPage < uiState.pageCount) {
                        PdfPageView(
                          engine = engine,
                          pageIndex = rightPage,
                          dimension = uiState.pageDimensions[rightPage],
                          zoomScale = zoomScale,
                          marginCropScale = uiState.effectiveCropScale,
                          rotationDegrees = uiState.viewRotationDegrees,
                          readingTheme = prefs.readingTheme,
                          isAnnotationMode = uiState.isAnnotationMode,
                          activeTool = prefs.activeTool,
                          activeColorArgb = prefs.activeColorArgb,
                          activeStrokeWidthNorm = activeStrokeWidthNorm,
                          activeHighlighterAlpha = prefs.highlighterAlpha,
                          strokes = uiState.strokesByPage[rightPage].orEmpty(),
                          notes = uiState.notesByPage[rightPage].orEmpty(),
                          onCommitStroke = { pts -> viewModel.commitStroke(rightPage, pts) },
                          onEraseAt = { nx, ny -> viewModel.eraseAtPoint(rightPage, nx, ny) },
                          onTapNewNote = { nx, ny, kind ->
                            activeNoteDraft = NoteDraft(rightPage, nx, ny, existingNote = null, kind = kind)
                          },
                          onTapSignature = { nx, ny ->
                            if (viewModel.hasSavedSignature()) {
                              viewModel.stampSavedSignatureAt(rightPage, nx, ny)
                            } else {
                              pendingSignatureSpot = SignatureSpot(rightPage, nx, ny)
                              showSignatureDialog = true
                            }
                          },
                          onClickNote = { note ->
                            activeNoteDraft = NoteDraft(note.pageIndex, note.normX, note.normY, existingNote = note, kind = note.kind)
                          },
                          modifier = Modifier.weight(1f),
                        )
                      } else {
                        Spacer(Modifier.weight(1f))
                      }
                    }
                  }
                }
              }
            }

            // Left-edge quick brightness slide zone
            if (prefs.swipeBrightnessEnabled && !uiState.isAnnotationMode && zoomScale <= 1.03f) {
              Box(
                modifier = Modifier
                  .align(Alignment.CenterStart)
                  .fillMaxHeight(0.68f)
                  .width(34.dp)
                  .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                      change.consume()
                      val delta = -dragAmount / (size.height.toFloat().coerceAtLeast(240f))
                      viewModel.adjustBrightnessByDelta(delta)
                      brightnessHudVersion++
                    }
                  },
              )
            }
          }
        }
      }

      // --- Floating Brightness Swipe HUD ---
      AnimatedVisibility(
        visible = showBrightnessHud,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.CenterStart)
          .padding(start = 24.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = Color(0xDD151923),
          shadowElevation = 8.dp,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
          ) {
            Icon(
              Icons.Rounded.Brightness6,
              contentDescription = null,
              tint = Color(0xFFF5BA4B),
              modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = "Brillo ${(prefs.customBrightness * 100).roundToInt()}%",
              style = MaterialTheme.typography.labelLarge,
              color = Color.White,
            )
          }
        }
      }

      // --- Top-Right Floating Status Pills (Zoom Reset, Pomodoro, Jump-Back) ---
      Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
          .align(Alignment.TopEnd)
          .statusBarsPadding()
          .padding(top = if (showChrome || uiState.isAnnotationMode) 74.dp else 16.dp, end = 16.dp),
      ) {
        AnimatedVisibility(visible = zoomScale > 1.06f, enter = fadeIn(), exit = fadeOut()) {
          Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 4.dp,
            modifier = Modifier
              .clip(RoundedCornerShape(20.dp))
              .clickable {
                zoomScale = 1f
                panOffset = Offset.Zero
              },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
              Icon(Icons.Rounded.CenterFocusStrong, null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text(
                text = "${String.format("%.1f", zoomScale)}x • Ajustar",
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        }

        AnimatedVisibility(visible = uiState.pomodoroRemainingSeconds > 0, enter = fadeIn(), exit = fadeOut()) {
          val mins = uiState.pomodoroRemainingSeconds / 60
          val secs = uiState.pomodoroRemainingSeconds % 60
          Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 4.dp,
            modifier = Modifier
              .clip(RoundedCornerShape(20.dp))
              .clickable { viewModel.togglePomodoroPause() },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
              Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text(
                text = String.format("%02d:%02d", mins, secs) + if (uiState.pomodoroPaused) " (Pausa)" else "",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
              )
              Spacer(Modifier.width(6.dp))
              Icon(
                Icons.Rounded.Close,
                contentDescription = "Detener temporizador",
                modifier = Modifier
                  .size(16.dp)
                  .clickable { viewModel.startPomodoroMinutes(0) },
              )
            }
          }
        }

        AnimatedVisibility(visible = uiState.jumpReturnPage != null, enter = fadeIn(), exit = fadeOut()) {
          val backPage = uiState.jumpReturnPage ?: 0
          Surface(
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.95f),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 6.dp,
            modifier = Modifier
              .clip(RoundedCornerShape(20.dp))
              .clickable {
                viewModel.clearJumpReturn()
                jumpToPage(backPage, recordReturnOrigin = false)
              },
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
              Icon(
                Icons.AutoMirrored.Rounded.Undo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "Volver a pág. ${backPage + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary,
              )
            }
          }
        }
      }

      // --- Floating TTS Audio Mini-Player Pill ---
      AnimatedVisibility(
        visible = uiState.ttsState.isSpeaking,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.TopStart)
          .statusBarsPadding()
          .padding(top = if (showChrome || uiState.isAnnotationMode) 74.dp else 16.dp, start = 16.dp),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
          shape = RoundedCornerShape(22.dp),
          shadowElevation = 6.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          ) {
            Icon(
              Icons.Rounded.Headphones,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = "Pág. ${uiState.ttsState.currentPageIndex + 1}",
              style = MaterialTheme.typography.labelMedium,
            )
            IconButton(onClick = viewModel::toggleTts, modifier = Modifier.size(34.dp)) {
              Icon(
                imageVector = if (uiState.ttsState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = "Pausar/Reanudar voz",
                modifier = Modifier.size(20.dp),
              )
            }
            TextButton(
              onClick = viewModel::cycleTtsSpeechRate,
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
              Text("${String.format("%.2g", prefs.ttsSpeechRate)}x", style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = viewModel::stopTts, modifier = Modifier.size(32.dp)) {
              Icon(Icons.Rounded.Stop, contentDescription = "Detener voz", modifier = Modifier.size(18.dp))
            }
          }
        }
      }

      // --- Floating Auto-Scroll Mini Controller Pill ---
      AnimatedVisibility(
        visible = uiState.isAutoScrolling,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .navigationBarsPadding()
          .padding(bottom = 128.dp, end = 16.dp),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
          shape = RoundedCornerShape(22.dp),
          shadowElevation = 6.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          ) {
            IconButton(
              onClick = { viewModel.setAutoScrollSpeed(prefs.autoScrollSpeedPxPerSec - 20f) },
              modifier = Modifier.size(32.dp),
            ) {
              Icon(Icons.Rounded.Remove, contentDescription = "Más lento", modifier = Modifier.size(18.dp))
            }
            Text(
              text = "Auto ${prefs.autoScrollSpeedPxPerSec.roundToInt()}",
              style = MaterialTheme.typography.labelMedium,
            )
            IconButton(
              onClick = { viewModel.setAutoScrollSpeed(prefs.autoScrollSpeedPxPerSec + 20f) },
              modifier = Modifier.size(32.dp),
            ) {
              Icon(Icons.Rounded.Add, contentDescription = "Más rápido", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = viewModel::stopAutoScroll, modifier = Modifier.size(32.dp)) {
              Icon(Icons.Rounded.Stop, contentDescription = "Detener auto-scroll", modifier = Modifier.size(18.dp))
            }
          }
        }
      }

      // --- Top Bar ---
      AnimatedVisibility(
        visible = showChrome || uiState.isAnnotationMode,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
          tonalElevation = 6.dp,
          shadowElevation = 4.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .statusBarsPadding()
              .padding(horizontal = 8.dp, vertical = 6.dp),
          ) {
            IconButton(onClick = onNavigateBack) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
            }

            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = uiState.document?.title ?: "Cargando...",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (uiState.pageCount > 0) {
                Text(
                  text = "Pág. ${uiState.currentPage + 1} de ${uiState.pageCount}" +
                    if (uiState.isAnnotationMode) "  •  1 dedo marca • 2 dedos zoom/scroll" else "",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.clickable { showJumpDialog = true },
                )
              }
            }

            // Quick prev/next page arrows while marking
            if (uiState.isAnnotationMode && uiState.pageCount > 1 && !isCompactPhone) {
              IconButton(
                onClick = { jumpToPage(uiState.currentPage - 1) },
                enabled = uiState.currentPage > 0,
                modifier = Modifier.size(36.dp),
              ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Página anterior")
              }
              IconButton(
                onClick = { jumpToPage(uiState.currentPage + 1) },
                enabled = uiState.currentPage < uiState.pageCount - 1,
                modifier = Modifier.size(36.dp),
              ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Página siguiente")
              }
            }

            if (!isCompactPhone) {
              // In-PDF Text Search
              IconButton(onClick = { showSearchSheet = true }) {
                Icon(Icons.Rounded.Search, contentDescription = "Buscar en el PDF")
              }

              // Offline Text-to-Speech (Read Aloud)
              IconButton(onClick = viewModel::toggleTts) {
                Icon(
                  imageVector = Icons.Rounded.Headphones,
                  contentDescription = "Leer en voz alta",
                  tint = if (uiState.ttsState.isSpeaking) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurface
                  },
                )
              }
            }

            // Direct Pomodoro Timer button right in the Top Bar!
            if (uiState.pomodoroRemainingSeconds > 0) {
              val mins = uiState.pomodoroRemainingSeconds / 60
              val secs = uiState.pomodoroRemainingSeconds % 60
              Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                  .clip(RoundedCornerShape(14.dp))
                  .clickable { showPomodoroDialog = true },
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                  Icon(
                    Icons.Rounded.Timer,
                    contentDescription = "Pomodoro activo",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(Modifier.width(4.dp))
                  Text(
                    text = String.format("%02d:%02d", mins, secs),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                  )
                }
              }
              Spacer(Modifier.width(4.dp))
            } else if (!isCompactPhone) {
              IconButton(onClick = { showPomodoroDialog = true }) {
                Icon(Icons.Rounded.Timer, contentDescription = "Temporizador Pomodoro")
              }
            }

            // Brightness & Visual Comfort button (always visible on phones & tablets!)
            Surface(
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable { showComfortSheet = true },
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = if (isCompactPhone) 8.dp else 10.dp, vertical = 6.dp),
              ) {
                Icon(
                  Icons.Rounded.Brightness6,
                  contentDescription = "Brillo y comodidad",
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                  text = if (prefs.useSystemBrightness) {
                    "Auto"
                  } else {
                    "${(prefs.customBrightness * 100).roundToInt()}%"
                  },
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
            }

            Spacer(Modifier.width(2.dp))

            if (!isCompactPhone) {
              // Bookmark toggle
              IconButton(onClick = viewModel::toggleCurrentPageBookmark) {
                Icon(
                  imageVector = if (uiState.isCurrentPageBookmarked) {
                    Icons.Rounded.Bookmark
                  } else {
                    Icons.Outlined.BookmarkBorder
                  },
                  contentDescription = "Marcador",
                  tint = if (uiState.isCurrentPageBookmarked) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurface
                  },
                )
              }
            }

            // Pages, TOC, Bookmarks & Annotations drawer
            IconButton(onClick = { showOverviewSheet = true }) {
              Icon(Icons.Rounded.GridView, contentDescription = "Páginas, índice y notas")
            }

            // Export / More menu (holds Search, TTS, Pomodoro, Bookmark on compact phones!)
            Box {
              IconButton(onClick = { showExportMenu = true }) {
                Icon(
                  imageVector = if (isCompactPhone) Icons.Rounded.MoreVert else Icons.Rounded.IosShare,
                  contentDescription = if (isCompactPhone) "Más herramientas" else "Exportar y compartir",
                )
              }
              DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                if (isCompactPhone) {
                  DropdownMenuItem(
                    text = { Text("Buscar en el PDF") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    onClick = {
                      showExportMenu = false
                      showSearchSheet = true
                    },
                  )
                  DropdownMenuItem(
                    text = { Text(if (uiState.ttsState.isSpeaking) "Pausar voz alta" else "Leer en voz alta") },
                    leadingIcon = { Icon(Icons.Rounded.Headphones, null) },
                    onClick = {
                      showExportMenu = false
                      viewModel.toggleTts()
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Temporizador Pomodoro") },
                    leadingIcon = { Icon(Icons.Rounded.Timer, null) },
                    onClick = {
                      showExportMenu = false
                      showPomodoroDialog = true
                    },
                  )
                  DropdownMenuItem(
                    text = { Text(if (uiState.isCurrentPageBookmarked) "Quitar marcador" else "Guardar marcador") },
                    leadingIcon = {
                      Icon(
                        if (uiState.isCurrentPageBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        null,
                      )
                    },
                    onClick = {
                      showExportMenu = false
                      viewModel.toggleCurrentPageBookmark()
                    },
                  )
                  HorizontalDivider()
                }
                DropdownMenuItem(
                  text = { Text("Continuar en PC (Wi-Fi)") },
                  leadingIcon = { Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.primary) },
                  onClick = {
                    showExportMenu = false
                    viewModel.sendCurrentPageToPcViaWifi()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Editar firma guardada") },
                  leadingIcon = { Icon(Icons.Rounded.Gesture, null) },
                  onClick = {
                    showExportMenu = false
                    showSignatureDialog = true
                  },
                )
                DropdownMenuItem(
                  text = {
                    Text(
                      if (uiState.viewRotationDegrees == 0) {
                        "Rotar vista 90°"
                      } else {
                        "Rotar vista 90° (actual ${uiState.viewRotationDegrees}°)"
                      },
                    )
                  },
                  leadingIcon = { Icon(Icons.Rounded.Rotate90DegreesCw, null) },
                  onClick = {
                    showExportMenu = false
                    viewModel.rotateView90()
                  },
                )
                HorizontalDivider()
                DropdownMenuItem(
                  text = { Text("Guardar copia PDF con marcas") },
                  leadingIcon = { Icon(Icons.Outlined.SaveAlt, null) },
                  onClick = {
                    showExportMenu = false
                    val base = uiState.document?.title?.ifBlank { "documento" } ?: "documento"
                    saveAnnotatedLauncher.launch("${base}_anotado.pdf")
                  },
                )
                DropdownMenuItem(
                  text = { Text("Compartir PDF anotado") },
                  leadingIcon = { Icon(Icons.Outlined.Share, null) },
                  onClick = {
                    showExportMenu = false
                    viewModel.exportAndShareAnnotatedPdf { file ->
                      val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                      )
                      val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                      }
                      context.startActivity(Intent.createChooser(shareIntent, "Compartir PDF anotado"))
                    }
                  },
                )
                HorizontalDivider()
                DropdownMenuItem(
                  text = { Text("Compartir resumen de notas y marcadores") },
                  leadingIcon = { Icon(Icons.Outlined.Description, null) },
                  onClick = {
                    showExportMenu = false
                    shareNotesSummaryText()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Exportar Flashcards Anki (.csv)") },
                  leadingIcon = { Icon(Icons.Rounded.Style, null) },
                  onClick = {
                    showExportMenu = false
                    val base = uiState.document?.title?.ifBlank { "documento" } ?: "documento"
                    saveAnkiLauncher.launch("${base}_anki.csv")
                  },
                )
                DropdownMenuItem(
                  text = { Text("Enviar notas a Anki Studio") },
                  leadingIcon = { Icon(Icons.Rounded.Style, null, tint = MaterialTheme.colorScheme.primary) },
                  onClick = {
                    showExportMenu = false
                    val app = context.applicationContext as com.lumenpdf.reader.LumenPdfApp
                    val docTitle = uiState.document?.title?.ifBlank { "Documento PDF" } ?: "Documento PDF"
                    val notesList = uiState.notesByPage.values.flatten().filter { it.content.isNotBlank() }
                    val bmList = uiState.bookmarks
                    scope.launch {
                      val deckName = "PDF :: $docTitle"
                      var added = 0
                      for (n in notesList) {
                        app.ankiRepository.createManualCard(
                          deckName = deckName,
                          front = "$docTitle — Página ${n.pageIndex + 1}",
                          back = n.content.trim(),
                          tags = listOf("lumenpdf", "pag-${n.pageIndex + 1}"),
                        )
                        added++
                      }
                      if (added == 0) {
                        for (bm in bmList) {
                          app.ankiRepository.createManualCard(
                            deckName = deckName,
                            front = "$docTitle — Marcador pág. ${bm.pageIndex + 1}",
                            back = bm.label,
                            tags = listOf("lumenpdf", "marcador"),
                          )
                          added++
                        }
                      }
                      snackbarHostState.showSnackbar(
                        if (added > 0) "Se enviaron $added tarjetas a Anki Studio (\"$deckName\")"
                        else "Agregá notas o marcadores primero para crear tarjetas",
                      )
                    }
                  },
                )
              }
            }
          }
        }
      }

      // --- Floating Finger Annotation Dock ---
      AnimatedVisibility(
        visible = (showChrome || uiState.isAnnotationMode) && renderEngine != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = when (prefs.dockPosition) {
          DockPosition.BOTTOM -> Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(
              bottom = if (showChrome && !uiState.isAnnotationMode) 68.dp else 16.dp,
              start = 12.dp,
              end = 12.dp,
            )

          DockPosition.RIGHT -> Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 12.dp, top = 76.dp, bottom = 76.dp)

          DockPosition.LEFT -> Modifier
            .align(Alignment.CenterStart)
            .padding(start = 12.dp, top = 76.dp, bottom = 76.dp)
        },
      ) {
        AnnotationDock(
          isAnnotationMode = uiState.isAnnotationMode,
          preferences = prefs,
          canUndo = uiState.canUndo,
          canRedo = uiState.canRedo,
          onToggleAnnotationMode = viewModel::toggleAnnotationMode,
          onSelectColor = viewModel::selectColor,
          onSelectTool = { tool ->
          viewModel.selectTool(tool)
          if (tool == AnnotationTool.SIGNATURE && !viewModel.hasSavedSignature()) {
            showSignatureDialog = true
          }
        },
          onSelectWidth = viewModel::setActiveStrokeWidth,
          onCycleOpacity = viewModel::cycleHighlighterOpacity,
          onUndo = viewModel::undo,
          onRedo = viewModel::redo,
          onClearPage = { showClearConfirm = true },
          onCycleDockPosition = viewModel::cycleDockPosition,
        )
      }

      // --- Bottom Page Scrubber ---
      AnimatedVisibility(
        visible = showChrome && uiState.pageCount > 1 &&
          (!uiState.isAnnotationMode || prefs.dockPosition != DockPosition.BOTTOM),
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(horizontal = 20.dp, vertical = 10.dp),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
          shape = RoundedCornerShape(18.dp),
          tonalElevation = 6.dp,
          shadowElevation = 4.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 8.dp, vertical = 2.dp),
          ) {
            IconButton(
              onClick = { jumpToPage(uiState.currentPage - 1) },
              enabled = uiState.currentPage > 0,
              modifier = Modifier.size(36.dp),
            ) {
              Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Página anterior")
            }

            Slider(
              value = uiState.currentPage.toFloat(),
              onValueChange = { jumpToPage(it.roundToInt()) },
              valueRange = 0f..(uiState.pageCount - 1).coerceAtLeast(1).toFloat(),
              modifier = Modifier.weight(1f),
            )

            IconButton(
              onClick = { jumpToPage(uiState.currentPage + 1) },
              enabled = uiState.currentPage < uiState.pageCount - 1,
              modifier = Modifier.size(36.dp),
            ) {
              Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Página siguiente")
            }

            Text(
              text = "${uiState.currentPage + 1}/${uiState.pageCount}",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { showJumpDialog = true }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
      }

      // --- Warm Blue-Light Filter non-interactive overlay ---
      if (prefs.warmFilterAlpha > 0.01f) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFF8C00).copy(alpha = prefs.warmFilterAlpha)),
        )
      }

      // --- Extra Dim ("Ultra Tenue") non-interactive overlay ---
      if (prefs.extraDimAlpha > 0.01f) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = prefs.extraDimAlpha)),
        )
      }
    }
  }

  // --- Sheets & Dialogs ---

  if (showComfortSheet) {
    BrightnessComfortSheet(
      preferences = prefs,
      isAutoScrolling = uiState.isAutoScrolling,
      pomodoroMinutesSelected = uiState.pomodoroSelectedMinutes,
      onDismiss = { showComfortSheet = false },
      onApplyProfile = viewModel::applyComfortProfile,
      onBrightnessChange = viewModel::setCustomBrightness,
      onUseSystemBrightnessChange = viewModel::setUseSystemBrightness,
      onExtraDimChange = viewModel::setExtraDimAlpha,
      onWarmFilterChange = viewModel::setWarmFilterAlpha,
      onThemeChange = viewModel::setReadingTheme,
      onReadingModeChange = viewModel::setReadingMode,
      onCropMarginsChange = viewModel::setCropMarginsEnabled,
      onVolumeKeysChange = viewModel::setVolumeKeysPageTurn,
      onKeepScreenOnChange = viewModel::setKeepScreenOn,
      onSwipeBrightnessChange = viewModel::setSwipeBrightnessEnabled,
      onOrientationLockChange = viewModel::setOrientationLock,
      onToggleAutoScroll = viewModel::toggleAutoScroll,
      onAutoScrollSpeedChange = viewModel::setAutoScrollSpeed,
      onStartPomodoroMinutes = viewModel::startPomodoroMinutes,
    )
  }

  if (showOverviewSheet) {
    ReaderOverviewSheet(
      engine = renderEngine,
      pageCount = uiState.pageCount,
      currentPage = uiState.currentPage,
      tocItems = uiState.tocItems,
      tocLoading = uiState.tocLoading,
      bookmarks = uiState.bookmarks,
      annotatedSummaries = uiState.annotatedSummaries,
      onJumpToPage = { jumpToPage(it, recordReturnOrigin = true) },
      onRenameBookmark = viewModel::renameBookmark,
      onDeleteBookmark = viewModel::deleteBookmark,
      onShareNotesSummary = { shareNotesSummaryText() },
      onDismiss = { showOverviewSheet = false },
    )
  }

  if (showSearchSheet) {
    ReaderSearchSheet(
      query = uiState.searchQuery,
      isSearching = uiState.isSearching,
      searchProgress = uiState.searchProgress,
      hasSearched = uiState.hasSearched,
      results = uiState.searchResults,
      onQueryChange = viewModel::onSearchQueryChange,
      onExecuteSearch = viewModel::executeSearch,
      onClearSearch = viewModel::clearSearch,
      onSelectResult = { jumpToPage(it, recordReturnOrigin = true) },
      onDismiss = { showSearchSheet = false },
    )
  }

  if (showJumpDialog && uiState.pageCount > 0) {
    JumpToPageDialog(
      currentPage = uiState.currentPage,
      pageCount = uiState.pageCount,
      onDismiss = { showJumpDialog = false },
      onJump = { page ->
        jumpToPage(page, recordReturnOrigin = true)
        showJumpDialog = false
      },
    )
  }

  if (showClearConfirm) {
    AlertDialog(
      onDismissRequest = { showClearConfirm = false },
      title = { Text("Limpiar página ${uiState.currentPage + 1}") },
      text = { Text("¿Querés borrar todos los resaltados y trazos de la página actual? Podés deshacerlo con el botón Deshacer.") },
      confirmButton = {
        Button(
          onClick = {
            viewModel.clearPageAnnotations(uiState.currentPage)
            showClearConfirm = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text("Borrar") }
      },
      dismissButton = {
        TextButton(onClick = { showClearConfirm = false }) { Text("Cancelar") }
      },
    )
  }

  activeNoteDraft?.let { draft ->
    StickyNoteDialog(
      draft = draft,
      defaultColorArgb = prefs.activeColorArgb,
      onDismiss = { activeNoteDraft = null },
      onSave = { content, colorArgb ->
        viewModel.saveStickyNote(
          pageIndex = draft.pageIndex,
          normX = draft.normX,
          normY = draft.normY,
          content = content,
          colorArgb = colorArgb,
          existingNoteId = draft.existingNote?.id,
          kind = draft.kind,
        )
        activeNoteDraft = null
      },
      onDelete = draft.existingNote?.let { existing ->
        {
          viewModel.deleteStickyNote(existing)
          activeNoteDraft = null
        }
      },
    )
  }

  if (showSignatureDialog) {
    SignaturePadDialog(
      existingEncoded = prefs.savedSignatureJson,
      onDismiss = {
        showSignatureDialog = false
        pendingSignatureSpot = null
      },
      onSave = { curves ->
        viewModel.saveSignatureTemplate(curves)
        showSignatureDialog = false
        pendingSignatureSpot?.let { spot ->
          viewModel.stampSavedSignatureAt(spot.pageIndex, spot.normX, spot.normY)
          pendingSignatureSpot = null
        }
      },
      onDelete = {
        viewModel.deleteSavedSignature()
        showSignatureDialog = false
        pendingSignatureSpot = null
      },
    )
  }

  if (showPomodoroDialog) {
    PomodoroQuickDialog(
      remainingSeconds = uiState.pomodoroRemainingSeconds,
      isPaused = uiState.pomodoroPaused,
      modeLabel = uiState.pomodoroModeLabel,
      onStartMinutes = { mins, mode ->
        viewModel.startPomodoroMinutes(mins, mode)
        showPomodoroDialog = false
      },
      onTogglePause = viewModel::togglePomodoroPause,
      onStop = {
        viewModel.startPomodoroMinutes(0)
        showPomodoroDialog = false
      },
      onDismiss = { showPomodoroDialog = false },
    )
  }

  if (uiState.isExporting) {
    AlertDialog(
      onDismissRequest = {},
      title = { Text("Exportando PDF anotado...") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            "Grabando tus resaltados, recuadros y notas en el nuevo archivo PDF (${(uiState.exportProgress * 100).roundToInt()}%).",
          )
          LinearProgressIndicator(
            progress = { uiState.exportProgress },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {},
    )
  }
}

@Composable
private fun PomodoroQuickDialog(
  remainingSeconds: Int,
  isPaused: Boolean,
  modeLabel: String,
  onStartMinutes: (Int, String) -> Unit,
  onTogglePause: () -> Unit,
  onStop: () -> Unit,
  onDismiss: () -> Unit,
) {
  var customInput by remember { mutableStateOf("30") }
  val parsedCustom = customInput.trim().toIntOrNull()

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Temporizador Pomodoro")
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (remainingSeconds > 0) {
          val mins = remainingSeconds / 60
          val secs = remainingSeconds % 60
          Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
              modifier = Modifier.padding(14.dp),
            ) {
              Column {
                Text(
                  text = modeLabel.uppercase(),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = String.format("%02d:%02d", mins, secs),
                  style = MaterialTheme.typography.headlineMedium,
                  fontWeight = FontWeight.Bold,
                )
              }
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onTogglePause) {
                  Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = "Pausar o reanudar",
                  )
                }
                IconButton(onClick = onStop) {
                  Icon(Icons.Rounded.Stop, contentDescription = "Detener")
                }
              }
            }
          }
        }

        Text("Sesión de lectura", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(15, 25, 45, 60).forEach { mins ->
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onStartMinutes(mins, "Estudio") },
            ) {
              Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                Text("${mins}m", style = MaterialTheme.typography.labelLarge)
              }
            }
          }
        }

        Text("Descanso rápido", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          listOf(5, 10).forEach { mins ->
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onStartMinutes(mins, "Descanso") },
            ) {
              Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 9.dp)) {
                Text("Descanso ${mins}m", style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          OutlinedTextField(
            value = customInput,
            onValueChange = { customInput = it.filter { ch -> ch.isDigit() } },
            label = { Text("Minutos personalizados") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = { if (parsedCustom != null && parsedCustom in 1..180) onStartMinutes(parsedCustom, "Estudio") },
            enabled = parsedCustom != null && parsedCustom in 1..180,
          ) { Text("Iniciar") }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}

@Composable
private fun JumpToPageDialog(
  currentPage: Int,
  pageCount: Int,
  onDismiss: () -> Unit,
  onJump: (Int) -> Unit,
) {
  var input by remember { mutableStateOf("${currentPage + 1}") }
  val parsed = input.trim().toIntOrNull()
  val isValid = parsed != null && parsed in 1..pageCount

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ir a página") },
    text = {
      OutlinedTextField(
        value = input,
        onValueChange = { input = it.filter { ch -> ch.isDigit() } },
        label = { Text("Número de página (1 - $pageCount)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = { if (parsed != null) onJump(parsed - 1) },
        enabled = isValid,
      ) { Text("Ir") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
private fun StickyNoteDialog(
  draft: NoteDraft,
  defaultColorArgb: Int,
  onDismiss: () -> Unit,
  onSave: (String, Int) -> Unit,
  onDelete: (() -> Unit)?,
) {
  var content by remember { mutableStateOf(draft.existingNote?.content.orEmpty()) }
  var selectedColor by remember {
    mutableIntStateOf(draft.existingNote?.colorArgb ?: defaultColorArgb)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          when {
            draft.kind == "TEXT" && draft.existingNote == null -> "Cuadro de texto (Pág. ${draft.pageIndex + 1})"
            draft.kind == "TEXT" -> "Texto en PDF (Pág. ${draft.pageIndex + 1})"
            draft.existingNote == null -> "Nueva nota (Pág. ${draft.pageIndex + 1})"
            else -> "Nota (Pág. ${draft.pageIndex + 1})"
          },
        )
        if (onDelete != null) {
          IconButton(onClick = onDelete) {
            Icon(
              Icons.Outlined.Delete,
              contentDescription = "Eliminar nota",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          label = { Text("Escribí tu nota o comentario") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          LumenMarkerPalette.colors.forEach { option ->
            val isSelected = selectedColor == option.argb
            Box(
              modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(option.color)
                .border(
                  width = if (isSelected) 2.5.dp else 1.dp,
                  color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.25f),
                  shape = CircleShape,
                )
                .clickable { selectedColor = option.argb },
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(content, selectedColor) },
        enabled = content.isNotBlank(),
      ) { Text("Guardar") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
private fun SignaturePadDialog(
  existingEncoded: String?,
  onDismiss: () -> Unit,
  onSave: (List<List<NormalizedPoint>>) -> Unit,
  onDelete: () -> Unit,
) {
  val initialCurves = remember(existingEncoded) {
    AnnotationGeometry.decodeSignatureTemplate(existingEncoded)
  }
  val curves = remember { mutableStateListOf<List<NormalizedPoint>>().apply { addAll(initialCurves) } }
  val activeCurve = remember { mutableStateListOf<NormalizedPoint>() }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Gesture, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Firma guardada")
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Dibujá tu firma con el dedo o lápiz. Luego tocá cualquier parte del PDF en modo Firma para estamparla.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
        ) {
          Canvas(
            modifier = Modifier
              .fillMaxSize()
              .pointerInput(Unit) {
                detectDragGestures(
                  onDragStart = { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    activeCurve.clear()
                    activeCurve.add(
                      NormalizedPoint((offset.x / w).coerceIn(0.01f, 0.99f), (offset.y / h).coerceIn(0.01f, 0.99f)),
                    )
                  },
                  onDrag = { change, _ ->
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    activeCurve.add(
                      NormalizedPoint(
                        (change.position.x / w).coerceIn(0.01f, 0.99f),
                        (change.position.y / h).coerceIn(0.01f, 0.99f),
                      ),
                    )
                  },
                  onDragEnd = {
                    if (activeCurve.isNotEmpty()) {
                      curves.add(activeCurve.toList())
                      activeCurve.clear()
                    }
                  },
                  onDragCancel = { activeCurve.clear() },
                )
              },
          ) {
            val guideY = size.height * 0.78f
            drawLine(
              color = Color(0x448090B0),
              start = Offset(24f, guideY),
              end = Offset(size.width - 24f, guideY),
              strokeWidth = 2f,
            )

            fun drawSigCurve(pts: List<NormalizedPoint>) {
              if (pts.isEmpty()) return
              if (pts.size == 1) {
                drawCircle(
                  color = Color(0xFF111827),
                  radius = 3.5f,
                  center = Offset(pts[0].x * size.width, pts[0].y * size.height),
                )
                return
              }
              val p = Path().apply {
                moveTo(pts[0].x * size.width, pts[0].y * size.height)
                for (i in 1 until pts.size) {
                  val prev = pts[i - 1]
                  val curr = pts[i]
                  quadraticTo(
                    prev.x * size.width,
                    prev.y * size.height,
                    ((prev.x + curr.x) * 0.5f) * size.width,
                    ((prev.y + curr.y) * 0.5f) * size.height,
                  )
                }
                lineTo(pts.last().x * size.width, pts.last().y * size.height)
              }
              drawPath(
                path = p,
                color = Color(0xFF111827),
                style = Stroke(width = 5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
              )
            }

            curves.forEach { drawSigCurve(it) }
            if (activeCurve.isNotEmpty()) drawSigCurve(activeCurve)
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          TextButton(onClick = { curves.clear() }) { Text("Limpiar") }
          if (!existingEncoded.isNullOrBlank()) {
            TextButton(onClick = onDelete) {
              Text("Eliminar firma", color = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = curves.isNotEmpty(),
        onClick = {
          var minX = 1f
          var maxX = 0f
          var minY = 1f
          var maxY = 0f
          curves.forEach { c ->
            c.forEach { pt ->
              if (pt.x < minX) minX = pt.x
              if (pt.x > maxX) maxX = pt.x
              if (pt.y < minY) minY = pt.y
              if (pt.y > maxY) maxY = pt.y
            }
          }
          val spanX = (maxX - minX).coerceAtLeast(0.08f)
          val spanY = (maxY - minY).coerceAtLeast(0.08f)
          val normalized = curves.map { c ->
            AnnotationGeometry.simplifyPoints(
              c.map { pt ->
                NormalizedPoint(
                  x = 0.04f + ((pt.x - minX) / spanX) * 0.92f,
                  y = 0.08f + ((pt.y - minY) / spanY) * 0.84f,
                )
              },
              minDistanceNormalized = 0.004f,
            )
          }
          onSave(normalized)
        },
      ) { Text("Guardar") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}
