package com.lumenpdf.reader.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.PageDimension
import com.lumenpdf.reader.model.ReadingTheme
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.pdf.PdfColorFilters
import com.lumenpdf.reader.pdf.PdfRenderEngine
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders a single PDF page with GPU color-theme filters, optional smart margin auto-crop,
 * real-paper multiply highlighter compositing, straight underline & rectangle box tools,
 * smooth 1-finger marking (transparently yielding 2-finger zoom/pan), and sticky note pins.
 */
@Composable
fun PdfPageView(
  engine: PdfRenderEngine,
  pageIndex: Int,
  dimension: PageDimension?,
  zoomScale: Float,
  marginCropScale: Float,
  rotationDegrees: Int = 0,
  readingTheme: ReadingTheme,
  isAnnotationMode: Boolean,
  activeTool: AnnotationTool,
  activeColorArgb: Int,
  activeStrokeWidthNorm: Float,
  activeHighlighterAlpha: Float,
  strokes: List<AnnotationStroke>,
  notes: List<StickyNote>,
  onCommitStroke: (List<NormalizedPoint>) -> Unit,
  onEraseAt: (Float, Float) -> Unit,
  onTapNewNote: (Float, Float, String) -> Unit,
  onTapSignature: (Float, Float) -> Unit = { _, _ -> },
  onClickNote: (StickyNote) -> Unit,
  modifier: Modifier = Modifier,
) {
  var resolvedDim by remember(pageIndex, dimension) {
    mutableStateOf(dimension ?: PageDimension(595, 842))
  }
  val normRotation = AnnotationGeometry.normalizeRotationDegrees(rotationDegrees)
  var pageBitmap by remember(pageIndex, normRotation) { mutableStateOf<Bitmap?>(null) }

  val activePoints = remember(pageIndex) { mutableStateListOf<NormalizedPoint>() }

  val latestIsAnnotating by rememberUpdatedState(isAnnotationMode)
  val latestTool by rememberUpdatedState(activeTool)
  val latestRotation by rememberUpdatedState(normRotation)
  val latestOnCommit by rememberUpdatedState(onCommitStroke)
  val latestOnErase by rememberUpdatedState(onEraseAt)
  val latestOnTapNote by rememberUpdatedState(onTapNewNote)
  val latestOnTapSignature by rememberUpdatedState(onTapSignature)

  LaunchedEffect(engine, pageIndex) {
    if (dimension == null) {
      resolvedDim = engine.getPageDimension(pageIndex)
    }
  }

  val baseAspect = resolvedDim.aspectRatio.coerceIn(0.45f, 2.2f)
  val aspectRatio = if (normRotation % 180 != 0) (1f / baseAspect).coerceIn(0.45f, 2.2f) else baseAspect
  val colorFilter = remember(readingTheme) { PdfColorFilters.forTheme(readingTheme) }
  val placeholderBg = PdfColorFilters.pagePlaceholderColor(readingTheme)
  val effectiveCrop = marginCropScale.coerceIn(1f, 1.45f)

  BoxWithConstraints(
    modifier = modifier
      .aspectRatio(aspectRatio)
      .shadow(elevation = 4.dp, shape = RoundedCornerShape(4.dp))
      .clip(RoundedCornerShape(4.dp))
      .clipToBounds()
      .background(placeholderBg),
  ) {
    val density = LocalDensity.current
    val widthPx = with(density) { maxWidth.toPx() }.roundToInt().coerceAtLeast(360)
    val heightPx = with(density) { maxHeight.toPx() }.roundToInt().coerceAtLeast(360)

    val renderWidthPx = remember(widthPx, zoomScale, effectiveCrop) {
      AnnotationGeometry.computeRenderWidth(widthPx, zoomScale * effectiveCrop)
    }

    LaunchedEffect(engine, pageIndex, renderWidthPx, normRotation) {
      val bmp = engine.renderPage(pageIndex, renderWidthPx, normRotation)
      if (bmp != null && !bmp.isRecycled) {
        pageBitmap = bmp
      }
    }

    // Inner scaled layer: when margin auto-crop is ON, both PDF content and annotation coordinates
    // scale identically, and Compose automatically inverse-transforms touch points!
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          scaleX = effectiveCrop
          scaleY = effectiveCrop
        },
    ) {
      Canvas(
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
          .pointerInput(pageIndex, latestIsAnnotating) {
            if (!latestIsAnnotating) return@pointerInput

            awaitEachGesture {
              val down = awaitFirstDown(requireUnconsumed = false)
              val w = size.width.toFloat().coerceAtLeast(1f)
              val h = size.height.toFloat().coerceAtLeast(1f)
              val startPt = NormalizedPoint(
                x = (down.position.x / w).coerceIn(0f, 1f),
                y = (down.position.y / h).coerceIn(0f, 1f),
              )

              var cancelledByMultiTouch = false
              val tool = latestTool

              if (tool == AnnotationTool.STICKY_NOTE ||
                tool == AnnotationTool.TEXT_BOX ||
                tool == AnnotationTool.SIGNATURE
              ) {
                var movedTooMuch = false
                while (true) {
                  val event = awaitPointerEvent(PointerEventPass.Main)
                  if (event.changes.count { it.pressed } >= 2) {
                    cancelledByMultiTouch = true
                    break
                  }
                  val change = event.changes.firstOrNull { it.id == down.id } ?: break
                  if ((change.position - down.position).getDistance() > 28f) {
                    movedTooMuch = true
                  }
                  if (!change.pressed) {
                    if (!movedTooMuch) {
                      change.consume()
                      val canonical = AnnotationGeometry.rotatePointViewToPage(startPt, latestRotation)
                      when (tool) {
                        AnnotationTool.SIGNATURE -> latestOnTapSignature(canonical.x, canonical.y)
                        AnnotationTool.TEXT_BOX -> latestOnTapNote(canonical.x, canonical.y, "TEXT")
                        else -> latestOnTapNote(canonical.x, canonical.y, "PIN")
                      }
                    }
                    break
                  }
                }
                return@awaitEachGesture
              }

              if (tool == AnnotationTool.ERASER) {
                val canonical = AnnotationGeometry.rotatePointViewToPage(startPt, latestRotation)
                latestOnErase(canonical.x, canonical.y)
              } else {
                activePoints.clear()
                activePoints.add(startPt)
              }

              while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount >= 2) {
                  cancelledByMultiTouch = true
                  activePoints.clear()
                  break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val pt = NormalizedPoint(
                  x = (change.position.x / w).coerceIn(0f, 1f),
                  y = (change.position.y / h).coerceIn(0f, 1f),
                )

                if (change.pressed) {
                  change.consume()
                  when (tool) {
                    AnnotationTool.ERASER -> {
                      val canonical = AnnotationGeometry.rotatePointViewToPage(pt, latestRotation)
                      latestOnErase(canonical.x, canonical.y)
                    }
                    AnnotationTool.HIGHLIGHTER_STRAIGHT,
                    AnnotationTool.UNDERLINE_STRAIGHT,
                    -> {
                      val snapped = AnnotationGeometry.snapStraightLine(startPt, pt)
                      activePoints.clear()
                      activePoints.addAll(snapped)
                    }
                    AnnotationTool.RECTANGLE_BOX -> {
                      val boxPts = AnnotationGeometry.normalizeRectPoints(startPt, pt)
                      activePoints.clear()
                      activePoints.addAll(boxPts)
                    }
                    else -> activePoints.add(pt)
                  }
                } else {
                  change.consume()
                  if (!cancelledByMultiTouch && tool != AnnotationTool.ERASER && activePoints.isNotEmpty()) {
                    val rot = latestRotation
                    val canonicalList = if (rot == 0) {
                      activePoints.toList()
                    } else {
                      activePoints.map { AnnotationGeometry.rotatePointViewToPage(it, rot) }
                    }
                    latestOnCommit(canonicalList)
                  }
                  activePoints.clear()
                  break
                }
              }
            }
          },
      ) {
        val bmp = pageBitmap
        if (bmp != null && !bmp.isRecycled) {
          drawImage(
            image = bmp.asImageBitmap(),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            colorFilter = colorFilter,
          )
        }

        for (stroke in strokes) {
          val viewPts = if (normRotation == 0) {
            stroke.points
          } else {
            stroke.points.map { AnnotationGeometry.rotatePointPageToView(it, normRotation) }
          }
          drawStrokeItem(
            points = viewPts,
            tool = stroke.tool,
            color = Color(stroke.colorArgb),
            widthNormalized = stroke.widthNormalized,
            alpha = stroke.alpha,
            readingTheme = readingTheme,
          )
        }

        if (activePoints.isNotEmpty()) {
          val isTranslucent = activeTool == AnnotationTool.HIGHLIGHTER_FREE ||
            activeTool == AnnotationTool.HIGHLIGHTER_STRAIGHT ||
            activeTool == AnnotationTool.RECTANGLE_BOX
          drawStrokeItem(
            points = activePoints,
            tool = activeTool,
            color = Color(activeColorArgb),
            widthNormalized = activeStrokeWidthNorm,
            alpha = if (isTranslucent) activeHighlighterAlpha else 1f,
            readingTheme = readingTheme,
          )
        }
      }

      // Sticky note pins & inline free text boxes
      notes.forEach { note ->
        val viewPos = AnnotationGeometry.rotatePointPageToView(
          NormalizedPoint(note.normX, note.normY),
          normRotation,
        )
        if (note.kind == "TEXT") {
          val xOffset = (viewPos.x * widthPx).roundToInt().coerceIn(8, (widthPx - 80).coerceAtLeast(8))
          val yOffset = (viewPos.y * heightPx).roundToInt().coerceIn(8, (heightPx - 40).coerceAtLeast(8))
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color(0xEBFFFFFF),
            shadowElevation = 2.dp,
            modifier = Modifier
              .offset { IntOffset(xOffset, yOffset) }
              .widthIn(min = 44.dp, max = 210.dp)
              .border(1.5.dp, Color(note.colorArgb), RoundedCornerShape(6.dp))
              .clickable { onClickNote(note) },
          ) {
            Text(
              text = note.content,
              style = MaterialTheme.typography.bodySmall,
              color = Color(0xFF111827),
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            )
          }
        } else {
          val pinSizeDp = 30.dp
          val halfPinPx = with(density) { (pinSizeDp / 2).toPx() }
          val xOffset = (viewPos.x * widthPx - halfPinPx).roundToInt()
          val yOffset = (viewPos.y * heightPx - halfPinPx).roundToInt()

          Surface(
            shape = CircleShape,
            color = Color(note.colorArgb),
            shadowElevation = 4.dp,
            modifier = Modifier
              .offset { IntOffset(xOffset, yOffset) }
              .size(pinSizeDp)
              .border(2.dp, Color.White, CircleShape)
              .clickable { onClickNote(note) },
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.StickyNote2,
                contentDescription = "Ver nota",
                tint = Color(0xFF1E222B),
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
      }
    }

    if (pageBitmap == null) {
      CircularProgressIndicator(
        modifier = Modifier
          .align(Alignment.Center)
          .size(28.dp),
        strokeWidth = 2.5.dp,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
      )
    }
  }
}

private fun DrawScope.drawStrokeItem(
  points: List<NormalizedPoint>,
  tool: AnnotationTool,
  color: Color,
  widthNormalized: Float,
  alpha: Float,
  readingTheme: ReadingTheme,
) {
  if (points.isEmpty()) return

  if (tool == AnnotationTool.RECTANGLE_BOX && points.size >= 2) {
    val left = min(points[0].x, points[1].x) * size.width
    val top = min(points[0].y, points[1].y) * size.height
    val right = max(points[0].x, points[1].x) * size.width
    val bottom = max(points[0].y, points[1].y) * size.height
    val rectW = (right - left).coerceAtLeast(2f)
    val rectH = (bottom - top).coerceAtLeast(2f)
    val corner = (size.width * 0.008f).coerceIn(6f, 14f)
    val fillBlend = if (readingTheme == ReadingTheme.NIGHT) BlendMode.Screen else BlendMode.Multiply
    val fillAlpha = if (readingTheme == ReadingTheme.NIGHT) (alpha * 0.35f) else (alpha * 0.42f)

    drawRoundRect(
      color = color.copy(alpha = fillAlpha.coerceIn(0.10f, 0.35f)),
      topLeft = Offset(left, top),
      size = Size(rectW, rectH),
      cornerRadius = CornerRadius(corner, corner),
      blendMode = fillBlend,
    )
    drawRoundRect(
      color = color.copy(alpha = 0.92f),
      topLeft = Offset(left, top),
      size = Size(rectW, rectH),
      cornerRadius = CornerRadius(corner, corner),
      style = Stroke(width = (widthNormalized * size.width).coerceIn(3f, 8f)),
      blendMode = BlendMode.SrcOver,
    )
    return
  }

  val isHighlighter = tool == AnnotationTool.HIGHLIGHTER_FREE ||
    tool == AnnotationTool.HIGHLIGHTER_STRAIGHT

  val strokePx = (widthNormalized * size.width).coerceAtLeast(3f)

  val blendMode = when {
    !isHighlighter -> BlendMode.SrcOver
    readingTheme == ReadingTheme.NIGHT -> BlendMode.Screen
    else -> BlendMode.Multiply
  }

  val effectiveColor = when {
    !isHighlighter -> color.copy(alpha = 1f)
    readingTheme == ReadingTheme.NIGHT -> color.copy(alpha = (alpha * 0.85f).coerceIn(0.22f, 0.55f))
    else -> color.copy(alpha = alpha.coerceIn(0.22f, 0.68f))
  }

  if (points.size == 1) {
    val p = points[0]
    drawCircle(
      color = effectiveColor,
      radius = strokePx * 0.5f,
      center = Offset(p.x * size.width, p.y * size.height),
      blendMode = blendMode,
    )
    return
  }

  val path = Path().apply {
    val first = points[0]
    moveTo(first.x * size.width, first.y * size.height)
    for (i in 1 until points.size) {
      val prev = points[i - 1]
      val curr = points[i]
      val midX = (prev.x + curr.x) * 0.5f * size.width
      val midY = (prev.y + curr.y) * 0.5f * size.height
      quadraticTo(prev.x * size.width, prev.y * size.height, midX, midY)
    }
    val last = points.last()
    lineTo(last.x * size.width, last.y * size.height)
  }

  drawPath(
    path = path,
    color = effectiveColor,
    style = Stroke(
      width = strokePx,
      cap = StrokeCap.Round,
      join = StrokeJoin.Round,
    ),
    blendMode = blendMode,
  )
}
