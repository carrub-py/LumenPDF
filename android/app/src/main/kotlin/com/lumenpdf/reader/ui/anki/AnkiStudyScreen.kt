package com.lumenpdf.reader.ui.anki

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumenpdf.reader.anki.AnkiRepository
import com.lumenpdf.reader.anki.AnkiStudyMode
import com.lumenpdf.reader.anki.AnkiStudyTheme
import com.lumenpdf.reader.anki.AnkiTemplateEngine
import com.lumenpdf.reader.anki.DiffSegmentStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AnkiStudyScreen(
  viewModel: AnkiStudyViewModel,
  onNavigateBack: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val haptic = LocalHapticFeedback.current

  // Local MediaPlayer for `[sound:...]` audio files (with sequential queue & playback speed on API 23+)
  val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }
  val currentPlaybackRate by rememberUpdatedState(uiState.playbackRate)

  fun releaseActivePlayer() {
    val prev = mediaPlayerHolder[0] ?: return
    mediaPlayerHolder[0] = null
    runCatching { prev.setOnCompletionListener(null) }
    runCatching { prev.stop() }
    runCatching { prev.release() }
  }

  fun playAudioSequence(urls: List<String>, startIndex: Int = 0) {
    if (startIndex !in urls.indices) return
    val pair = viewModel.repository.resolveMediaFromUrl(urls[startIndex])
    if (pair == null) {
      playAudioSequence(urls, startIndex + 1)
      return
    }
    val file = pair.first
    releaseActivePlayer()
    runCatching {
      val mp = MediaPlayer().apply {
        setDataSource(file.absolutePath)
        setOnCompletionListener {
          if (startIndex + 1 < urls.size) {
            playAudioSequence(urls, startIndex + 1)
          }
        }
        prepare()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
          runCatching { playbackParams = PlaybackParams().setSpeed(currentPlaybackRate) }
        }
        start()
      }
      mediaPlayerHolder[0] = mp
    }
  }

  fun playAudioUrl(url: String) {
    playAudioSequence(listOf(url), 0)
  }

  DisposableEffect(Unit) {
    onDispose {
      releaseActivePlayer()
    }
  }

  // Autoplay audio sequence on card change or reveal
  val currentCard = uiState.currentCard
  val rendered = uiState.rendered
  val activeAudios = remember(rendered, uiState.revealed) {
    when {
      rendered == null -> emptyList()
      uiState.revealed && rendered.backAudios.isNotEmpty() -> rendered.backAudios
      else -> rendered.frontAudios
    }
  }

  LaunchedEffect(currentCard?.id, uiState.revealed, uiState.autoPlayAudio) {
    if (uiState.autoPlayAudio && activeAudios.isNotEmpty()) {
      playAudioSequence(activeAudios.map { it.url })
    }
  }

  val (stageBg, cardBg, cardFg) = when (uiState.theme) {
    AnkiStudyTheme.LIGHT -> Triple(Color(0xFFF1EFE8), Color(0xFFFFFFFF), Color(0xFF1B2130))
    AnkiStudyTheme.SEPIA -> Triple(Color(0xFFECE2CC), Color(0xFFF8F1DF), Color(0xFF2E2416))
    AnkiStudyTheme.OLED -> Triple(Color(0xFF000000), Color(0xFF0A0D12), Color(0xFFF3F6FC))
    AnkiStudyTheme.DARK -> Triple(Color(0xFF0F131B), Color(0xFF182030), Color(0xFFF0F3FA))
  }

  val sessionTotal = uiState.reviewedCount + uiState.queue.size
  val progressFrac = if (sessionTotal > 0) uiState.reviewedCount.toFloat() / sessionTotal else 1f
  val accuracyPct = if (uiState.reviewedCount > 0) ((uiState.correctCount * 100.0) / uiState.reviewedCount).roundToInt() else 100

  // Smooth 3D tilt animation when flipping card
  val flipScale by animateFloatAsState(
    targetValue = if (uiState.revealed) 1f else 0.99f,
    animationSpec = tween(220),
    label = "cardFlipScale",
  )

  // Touch Swipe Gesture state (Swipe Left = Again, Right = Good, Up = Easy when revealed!)
  var dragOffsetX by remember(currentCard?.id, uiState.revealed) { mutableFloatStateOf(0f) }
  var dragOffsetY by remember(currentCard?.id, uiState.revealed) { mutableFloatStateOf(0f) }

  Surface(
    modifier = Modifier
      .fillMaxSize()
      .background(stageBg)
      .statusBarsPadding()
      .navigationBarsPadding(),
    color = stageBg,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Top Header
      Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(onClick = onNavigateBack) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                uiState.deck?.shortName ?: "Estudiar",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                "${uiState.reviewedCount} revisadas · ${uiState.queue.size} restantes" +
                  if (uiState.reviewedCount > 0) " · $accuracyPct%" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (uiState.comboStreak >= 2) {
              Surface(
                shape = RoundedCornerShape(99.dp),
                color = Color(0xFFF5BA4B).copy(alpha = 0.22f),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                  Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = Color(0xFFF5BA4B), modifier = Modifier.size(14.dp))
                  Text("x${uiState.comboStreak}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = Color(0xFFF5BA4B))
                }
              }
            }
            IconButton(onClick = viewModel::toggleScratchpad) {
              Icon(
                Icons.Rounded.Draw,
                contentDescription = "Pizarra táctil",
                tint = if (uiState.showScratchpad) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
              )
            }
            IconButton(onClick = viewModel::undoLast, enabled = uiState.canUndo) {
              Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Deshacer")
            }
          }

          // Study Mode & Theme Switcher Row
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            LazyRow(
              modifier = Modifier.weight(1f),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              items(AnkiStudyMode.entries) { m ->
                FilterChip(
                  selected = uiState.mode == m,
                  onClick = { viewModel.setMode(m) },
                  label = { Text(m.label, style = MaterialTheme.typography.labelSmall) },
                )
              }
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
              listOf(
                AnkiStudyTheme.DARK to Color(0xFF1A2335),
                AnkiStudyTheme.LIGHT to Color(0xFFFFFFFF),
                AnkiStudyTheme.SEPIA to Color(0xFFEAD8B2),
                AnkiStudyTheme.OLED to Color(0xFF000000),
              ).forEach { (t, dotColor) ->
                Box(
                  modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(
                      width = if (uiState.theme == t) 2.dp else 1.dp,
                      color = if (uiState.theme == t) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f),
                      shape = CircleShape,
                    )
                    .clickable { viewModel.setTheme(t) },
                )
              }
            }
          }

          LinearProgressIndicator(
            progress = { progressFrac.coerceIn(0f, 1f) },
            modifier = Modifier
              .fillMaxWidth()
              .height(4.dp),
          )
        }
      }

      // Main Study Content
      when {
        uiState.isLoading -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
        }

        currentCard == null || rendered == null -> {
          // Celebration Session Summary
          Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(
              shape = RoundedCornerShape(24.dp),
              border = BorderStroke(1.dp, Color(0xFF4CD98C).copy(alpha = 0.5f)),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
              Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  Icons.Rounded.CheckCircle,
                  contentDescription = null,
                  tint = Color(0xFF4CD98C),
                  modifier = Modifier.size(54.dp),
                )
                Text(
                  if (uiState.reviewedCount > 0) "¡Sesión completada!" else "¡Estás al día!",
                  style = MaterialTheme.typography.headlineSmall,
                  fontWeight = FontWeight.ExtraBold,
                )
                Text(
                  if (uiState.reviewedCount > 0) {
                    "Repasaste ${uiState.reviewedCount} tarjetas con $accuracyPct% de precisión" +
                      if (uiState.bestCombo >= 3) " (mejor racha: ${uiState.bestCombo} seguidas)." else "."
                  } else {
                    "No quedan tarjetas pendientes en este modo."
                  },
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Button(onClick = { viewModel.setMode(AnkiStudyMode.CRAM) }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Repaso libre")
                  }
                  OutlinedButton(onClick = { viewModel.setMode(AnkiStudyMode.QUIZ) }) {
                    Icon(Icons.Rounded.Quiz, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Quiz")
                  }
                }
                OutlinedButton(onClick = onNavigateBack, modifier = Modifier.fillMaxWidth()) {
                  Text("Volver a Mazos")
                }
              }
            }
          }
        }

        else -> {
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            // Swipe Feedback Pill when dragging card
            val swipeHint = when {
              !uiState.revealed || uiState.mode == AnkiStudyMode.QUIZ -> null
              dragOffsetX < -95f -> "← Otra vez" to Color(0xFFFF6B6B)
              dragOffsetX > 95f -> "Bien →" to Color(0xFF4CD98C)
              dragOffsetY < -95f -> "↑ Fácil" to Color(0xFF7DA6FF)
              else -> null
            }

            // Flashcard Container with Swipe Gestures on Header/Frame
            Card(
              shape = RoundedCornerShape(22.dp),
              colors = CardDefaults.cardColors(containerColor = cardBg),
              border = BorderStroke(
                width = if (swipeHint != null) 2.dp else 1.dp,
                color = swipeHint?.second
                  ?: if (uiState.revealed) Color(0xFF4CD98C).copy(alpha = 0.45f) else Color.Gray.copy(alpha = 0.25f),
              ),
              elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .offset { IntOffset(dragOffsetX.roundToInt(), (dragOffsetY * 0.45f).roundToInt()) }
                .graphicsLayer {
                  scaleX = flipScale
                  scaleY = flipScale
                  rotationZ = (dragOffsetX / 36f).coerceIn(-8f, 8f)
                },
            ) {
              Column(modifier = Modifier.fillMaxSize()) {
                // Card Meta Header (also acts as touch-swipe handle when revealed!)
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(currentCard.id, uiState.revealed, uiState.mode) {
                      if (!uiState.revealed || uiState.mode == AnkiStudyMode.QUIZ) return@pointerInput
                      detectDragGestures(
                        onDragEnd = {
                          when {
                            dragOffsetX < -120f -> {
                              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                              viewModel.answerCurrent(1)
                            }
                            dragOffsetX > 120f -> {
                              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                              viewModel.answerCurrent(3)
                            }
                            dragOffsetY < -110f && abs(dragOffsetX) < 120f -> {
                              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                              viewModel.answerCurrent(4)
                            }
                          }
                          dragOffsetX = 0f
                          dragOffsetY = 0f
                        },
                        onDragCancel = {
                          dragOffsetX = 0f
                          dragOffsetY = 0f
                        },
                      ) { change, dragAmount ->
                        change.consume()
                        dragOffsetX += dragAmount.x
                        dragOffsetY += dragAmount.y
                      }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    val stateColor = when (currentCard.state.name) {
                      "NEW" -> Color(0xFF7DA6FF)
                      "REVIEW" -> Color(0xFF4CD98C)
                      else -> Color(0xFFF5BA4B)
                    }
                    Surface(shape = RoundedCornerShape(99.dp), color = stateColor.copy(alpha = 0.2f)) {
                      Text(
                        when (currentCard.state.name) {
                          "NEW" -> "Nueva"
                          "REVIEW" -> "Repaso · ${currentCard.intervalDays.roundToInt()}d"
                          else -> "Aprendiendo"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = stateColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                      )
                    }
                    if (swipeHint != null) {
                      Surface(shape = RoundedCornerShape(99.dp), color = swipeHint.second.copy(alpha = 0.22f)) {
                        Text(
                          swipeHint.first,
                          style = MaterialTheme.typography.labelSmall,
                          fontWeight = FontWeight.ExtraBold,
                          color = swipeHint.second,
                          modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                      }
                    } else if (uiState.revealed && uiState.mode != AnkiStudyMode.QUIZ) {
                      Text(
                        "Deslizá barra: ← Repetir · Bien → · ↑ Fácil",
                        style = MaterialTheme.typography.labelSmall,
                        color = cardFg.copy(alpha = 0.45f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }
                  Row {
                    IconButton(onClick = viewModel::toggleFlagCurrent, modifier = Modifier.size(32.dp)) {
                      Icon(
                        Icons.Rounded.Flag,
                        contentDescription = "Marcar",
                        tint = if (currentCard.flagged) Color(0xFFF5BA4B) else cardFg.copy(alpha = 0.55f),
                        modifier = Modifier.size(17.dp),
                      )
                    }
                    IconButton(onClick = viewModel::suspendCurrent, modifier = Modifier.size(32.dp)) {
                      Icon(
                        Icons.Rounded.PauseCircle,
                        contentDescription = "Suspender",
                        tint = cardFg.copy(alpha = 0.55f),
                        modifier = Modifier.size(17.dp),
                      )
                    }
                  }
                }

                // Audio Control Bar (when card has `[sound:...]`)
                if (activeAudios.isNotEmpty()) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .background(Color(0xFF7DA6FF).copy(alpha = 0.1f))
                      .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Button(
                      onClick = { playAudioSequence(activeAudios.map { it.url }) },
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                      modifier = Modifier.height(32.dp),
                    ) {
                      Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(15.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Audio", style = MaterialTheme.typography.labelSmall)
                    }
                    listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                      Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (uiState.playbackRate == spd) Color(0xFF7DA6FF) else Color.Transparent,
                        border = BorderStroke(1.dp, cardFg.copy(alpha = 0.22f)),
                        modifier = Modifier.clickable { viewModel.setPlaybackRate(spd) },
                      ) {
                        Text(
                          "${spd}x",
                          style = MaterialTheme.typography.labelSmall,
                          fontWeight = FontWeight.Bold,
                          color = if (uiState.playbackRate == spd) Color(0xFF0A1020) else cardFg,
                          modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                      }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = viewModel::toggleAutoPlayAudio, modifier = Modifier.size(28.dp)) {
                      Icon(
                        if (uiState.autoPlayAudio) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = "Autoplay audio",
                        tint = cardFg.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp),
                      )
                    }
                  }
                }

                // Typed Answer Diff Banner on Reveal (`{{type:...}}`)
                val expectedType = rendered.expectedTypeAnswer
                if (expectedType != null && uiState.revealed) {
                  val diff = remember(uiState.typedInput, expectedType) {
                    AnkiTemplateEngine.diffTypedAnswer(uiState.typedInput, expectedType)
                  }
                  Surface(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = if (diff.exactMatch) Color(0xFF4CD98C).copy(alpha = 0.16f) else Color(0xFFF5BA4B).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, if (diff.exactMatch) Color(0xFF4CD98C) else Color(0xFFF5BA4B)),
                  ) {
                    Column(
                      modifier = Modifier.padding(10.dp),
                      horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                      Text(
                        if (diff.exactMatch) "¡Exacto! 100% correcto" else "Coincidencia: ${diff.similarityPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = cardFg,
                      )
                      Text(
                        buildAnnotatedString {
                          diff.segments.forEach { seg ->
                            when (seg.status) {
                              DiffSegmentStatus.MATCH -> withStyle(SpanStyle(color = Color(0xFF4CD98C), fontWeight = FontWeight.Bold)) { append(seg.text) }
                              DiffSegmentStatus.EXTRA -> withStyle(SpanStyle(color = Color(0xFFFF6B6B), textDecoration = TextDecoration.LineThrough)) { append(seg.text) }
                              DiffSegmentStatus.MISSING -> withStyle(SpanStyle(color = Color(0xFFF5BA4B), fontWeight = FontWeight.Bold)) { append(seg.text) }
                            }
                          }
                        },
                        style = MaterialTheme.typography.titleMedium,
                      )
                    }
                  }
                }

                // Rich Card WebView (streams images/SVGs/audio straight from disk!)
                val htmlDoc = remember(currentCard.id, uiState.revealed, uiState.theme) {
                  AnkiTemplateEngine.buildCardWebViewDocument(
                    bodyHtml = if (uiState.revealed) rendered.backHtml else rendered.frontHtml,
                    deckCss = rendered.scopedCss,
                    theme = uiState.theme,
                  )
                }

                AnkiRichWebView(
                  html = htmlDoc,
                  repository = viewModel.repository,
                  onPlayAudio = { playAudioUrl(it) },
                  onZoomImage = { viewModel.setZoomImageUrl(it) },
                  modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                )

                // `{{type:...}}` input field on front
                if (expectedType != null && !uiState.revealed && uiState.mode != AnkiStudyMode.QUIZ) {
                  OutlinedTextField(
                    value = uiState.typedInput,
                    onValueChange = viewModel::setTypedInput,
                    label = { Text("Escribí tu respuesta") },
                    singleLine = true,
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 12.dp, vertical = 8.dp),
                  )
                }
              }
            }

            // Collapsible Touch Scratchpad (practice formulas, kanjis, diagrams!)
            if (uiState.showScratchpad) {
              AnkiTouchScratchpad(
                cardId = currentCard.id,
                lightSurface = uiState.theme == AnkiStudyTheme.LIGHT || uiState.theme == AnkiStudyTheme.SEPIA,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(170.dp),
              )
            }

            // QUIZ 4-Option Choices
            if (uiState.mode == AnkiStudyMode.QUIZ && uiState.quizChoices.size > 1) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                uiState.quizChoices.forEachIndexed { idx, choice ->
                  val picked = uiState.selectedQuizIdx == idx
                  val done = uiState.selectedQuizIdx != null
                  val border = when {
                    done && choice.isCorrect -> Color(0xFF4CD98C)
                    done && picked && !choice.isCorrect -> Color(0xFFFF6B6B)
                    else -> MaterialTheme.colorScheme.outlineVariant
                  }
                  val bg = when {
                    done && choice.isCorrect -> Color(0xFF4CD98C).copy(alpha = 0.2f)
                    done && picked && !choice.isCorrect -> Color(0xFFFF6B6B).copy(alpha = 0.2f)
                    else -> MaterialTheme.colorScheme.surface
                  }
                  Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = bg,
                    border = BorderStroke(1.2.dp, border),
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable(enabled = !done) { viewModel.selectQuizChoice(idx) },
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                      Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(26.dp),
                      ) {
                        Box(contentAlignment = Alignment.Center) {
                          Text(
                            ('A' + idx).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                          )
                        }
                      }
                      Text(
                        choice.label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }
                }
              }
            }

            // Bottom Action / SRS Rating Dock
            if (!uiState.revealed) {
              Button(
                onClick = viewModel::revealAnswer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(52.dp),
              ) {
                Icon(Icons.Rounded.Visibility, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Mostrar respuesta", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              }
            } else if (uiState.mode == AnkiStudyMode.QUIZ && uiState.selectedQuizIdx != null) {
              val isRight = uiState.quizChoices.getOrNull(uiState.selectedQuizIdx!!)?.isCorrect == true
              Button(
                onClick = { viewModel.answerCurrent(if (isRight) 3 else 1) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(52.dp),
              ) {
                Text("Siguiente pregunta", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              }
            } else {
              val ivl = uiState.intervals
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
              ) {
                RatingButton(
                  label = "Otra vez",
                  sub = if (uiState.mode == AnkiStudyMode.SRS) ivl?.again ?: "1 min" else "Repetir",
                  color = Color(0xFFFF6B6B),
                  modifier = Modifier.weight(1f),
                  onClick = { viewModel.answerCurrent(1) },
                )
                RatingButton(
                  label = "Difícil",
                  sub = if (uiState.mode == AnkiStudyMode.SRS) ivl?.hard ?: "6 min" else "Cuesta",
                  color = Color(0xFFF5BA4B),
                  modifier = Modifier.weight(1f),
                  onClick = { viewModel.answerCurrent(2) },
                )
                RatingButton(
                  label = "Bien",
                  sub = if (uiState.mode == AnkiStudyMode.SRS) ivl?.good ?: "10 min" else "OK",
                  color = Color(0xFF4CD98C),
                  modifier = Modifier.weight(1f),
                  onClick = { viewModel.answerCurrent(3) },
                )
                RatingButton(
                  label = "Fácil",
                  sub = if (uiState.mode == AnkiStudyMode.SRS) ivl?.easy ?: "4 días" else "Fácil",
                  color = Color(0xFF7DA6FF),
                  modifier = Modifier.weight(1f),
                  onClick = { viewModel.answerCurrent(4) },
                )
              }
            }
          }
        }
      }
    }
  }

  // Fullscreen Image Lightbox Dialog
  uiState.zoomImageUrl?.let { imgUrl ->
    AnkiImageZoomDialog(
      imageUrl = imgUrl,
      repository = viewModel.repository,
      onDismiss = { viewModel.setZoomImageUrl(null) },
    )
  }
}

@Composable
private fun RatingButton(
  label: String,
  sub: String,
  color: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = color.copy(alpha = 0.18f),
    border = BorderStroke(1.2.dp, color.copy(alpha = 0.55f)),
    modifier = modifier
      .height(56.dp)
      .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1)
      Text(sub, style = MaterialTheme.typography.labelSmall, color = color.copy(alpha = 0.88f), maxLines = 1)
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AnkiRichWebView(
  html: String,
  repository: AnkiRepository,
  onPlayAudio: (String) -> Unit,
  onZoomImage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var lastLoadedHtml by remember { mutableStateOf("") }
  val currentRepo by rememberUpdatedState(repository)
  val currentPlayAudio by rememberUpdatedState(onPlayAudio)
  val currentZoomImage by rememberUpdatedState(onZoomImage)

  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      WebView(ctx).apply {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.builtInZoomControls = false
        settings.displayZoomControls = false

        addJavascriptInterface(
          object {
            @JavascriptInterface
            fun playAudio(url: String) {
              post { currentPlayAudio(url) }
            }

            @JavascriptInterface
            fun zoomImage(url: String) {
              post { currentZoomImage(url) }
            }
          },
          "LumenAnkiBridge",
        )

        webViewClient = object : WebViewClient() {
          override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            // Never navigate away from the card viewport
            return true
          }

          override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
          ): WebResourceResponse? {
            val uriStr = request?.url?.toString() ?: return null
            val resolved = currentRepo.resolveMediaFromUrl(uriStr) ?: return null
            val (file, mime) = resolved
            val charset = if (mime.startsWith("text/") || mime.contains("svg") || mime.contains("xml")) "UTF-8" else null
            return runCatching {
              WebResourceResponse(
                mime,
                charset,
                200,
                "OK",
                mapOf("Access-Control-Allow-Origin" to "*"),
                FileInputStream(file),
              )
            }.getOrNull()
          }
        }
      }
    },
    update = { webView ->
      if (lastLoadedHtml != html) {
        lastLoadedHtml = html
        webView.loadDataWithBaseURL(
          "https://${AnkiTemplateEngine.MEDIA_HOST}/",
          html,
          "text/html",
          "UTF-8",
          null,
        )
      }
    },
    onRelease = { webView ->
      runCatching {
        webView.stopLoading()
        webView.removeJavascriptInterface("LumenAnkiBridge")
        webView.webViewClient = WebViewClient()
        webView.loadUrl("about:blank")
        webView.destroy()
      }
    },
  )
}

private data class ScratchStroke(val color: Color, val points: List<Offset>)

@Composable
private fun AnkiTouchScratchpad(
  cardId: String,
  lightSurface: Boolean,
  modifier: Modifier = Modifier,
) {
  val palette = if (lightSurface) {
    listOf(Color(0xFF1D2638), Color(0xFF2B4C8C), Color(0xFF1B8C52), Color(0xFFD9383A))
  } else {
    listOf(Color(0xFFF5BA4B), Color(0xFF7DA6FF), Color(0xFF4CD98C), Color(0xFFFF6B6B))
  }
  var activeColor by remember(lightSurface) { mutableStateOf(palette.first()) }
  val strokes = remember(cardId) { mutableStateListOf<ScratchStroke>() }
  var currentPoints by remember(cardId) { mutableStateOf<List<Offset>>(emptyList()) }

  Card(
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = modifier,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Pizarra de práctica", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          palette.forEach { col ->
            Box(
              modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(col)
                .border(
                  if (activeColor == col) 2.dp else 0.dp,
                  MaterialTheme.colorScheme.onSurface,
                  CircleShape,
                )
                .clickable { activeColor = col },
            )
          }
          IconButton(
            onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.size(28.dp),
          ) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Deshacer trazo", modifier = Modifier.size(16.dp))
          }
          IconButton(
            onClick = { strokes.clear() },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.size(28.dp),
          ) {
            Icon(Icons.Rounded.Delete, contentDescription = "Limpiar pizarra", modifier = Modifier.size(16.dp))
          }
        }
      }

      Canvas(
        modifier = Modifier
          .fillMaxSize()
          .pointerInput(cardId, activeColor) {
            detectDragGestures(
              onDragStart = { start -> currentPoints = listOf(start) },
              onDragEnd = {
                if (currentPoints.isNotEmpty()) {
                  strokes.add(ScratchStroke(activeColor, currentPoints))
                  currentPoints = emptyList()
                }
              },
              onDragCancel = { currentPoints = emptyList() },
            ) { change, _ ->
              change.consume()
              currentPoints = currentPoints + change.position
            }
          },
      ) {
        fun drawPts(pts: List<Offset>, col: Color) {
          if (pts.isEmpty()) return
          val path = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
          }
          drawPath(
            path = path,
            color = col,
            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
          )
        }
        strokes.forEach { drawPts(it.points, it.color) }
        drawPts(currentPoints, activeColor)
      }
    }
  }
}

private data class ZoomMediaPayload(
  val bitmap: android.graphics.Bitmap? = null,
  val isSvg: Boolean = false,
  val failed: Boolean = false,
)

private fun decodeDownsampledBitmap(path: String, maxDimPx: Int = 2048): android.graphics.Bitmap? {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeFile(path, bounds)
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
  var sample = 1
  while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
    sample *= 2
  }
  val opts = BitmapFactory.Options().apply {
    inSampleSize = sample
    inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
  }
  return runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
}

@Composable
private fun AnkiImageZoomDialog(
  imageUrl: String,
  repository: AnkiRepository,
  onDismiss: () -> Unit,
) {
  var zoom by remember { mutableFloatStateOf(1f) }
  val payload by produceState<ZoomMediaPayload?>(initialValue = null, imageUrl) {
    value = withContext(Dispatchers.IO) {
      val resolved = repository.resolveMediaFromUrl(imageUrl) ?: return@withContext ZoomMediaPayload(failed = true)
      val (file, mime) = resolved
      if (mime.contains("svg")) {
        ZoomMediaPayload(isSvg = true)
      } else {
        val bmp = decodeDownsampledBitmap(file.absolutePath)
        if (bmp != null) ZoomMediaPayload(bitmap = bmp) else ZoomMediaPayload(failed = true)
      }
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxSize()
        .padding(16.dp),
      shape = RoundedCornerShape(18.dp),
      color = Color(0xEE0D111A),
    ) {
      Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = { zoom = (zoom - 0.35f).coerceAtLeast(0.75f) }) {
            Icon(Icons.Rounded.ZoomOut, contentDescription = "Alejar", tint = Color.White)
          }
          Text("${(zoom * 100).roundToInt()}%", color = Color.White, style = MaterialTheme.typography.labelMedium)
          IconButton(onClick = { zoom = (zoom + 0.35f).coerceAtMost(3.5f) }) {
            Icon(Icons.Rounded.ZoomIn, contentDescription = "Acercar", tint = Color.White)
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Cerrar", tint = Color.White)
          }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
          val state = payload
          when {
            state == null -> CircularProgressIndicator()
            state.bitmap != null -> {
              Image(
                bitmap = state.bitmap.asImageBitmap(),
                contentDescription = "Zoom imagen Anki",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                  .fillMaxSize()
                  .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                  },
              )
            }
            state.isSvg -> {
              val svgHtml = """<!doctype html><html><body style="margin:0;background:transparent;display:flex;align-items:center;justify-content:center;min-height:100vh;"><img src="$imageUrl" style="max-width:96%;height:auto;" /></body></html>"""
              AnkiRichWebView(
                html = svgHtml,
                repository = repository,
                onPlayAudio = {},
                onZoomImage = {},
                modifier = Modifier
                  .fillMaxSize()
                  .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                  },
              )
            }
            else -> {
              Text(
                "No se pudo mostrar esta imagen.",
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
        }
      }
    }
  }
}
