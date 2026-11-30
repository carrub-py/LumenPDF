package com.lumenpdf.reader.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.DockPosition
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating thumb-ergonomic toolbar for 1-tap multi-color finger highlighting,
 * straight-line highlight, straight underline, callout rectangle box, fine pen,
 * stroke eraser, sticky notes, adjustable thickness & opacity, undo/redo,
 * and instant repositioning (Bottom / Right / Left).
 */
@Composable
fun AnnotationDock(
  isAnnotationMode: Boolean,
  preferences: ReaderPreferences,
  canUndo: Boolean,
  canRedo: Boolean,
  onToggleAnnotationMode: () -> Unit,
  onSelectColor: (Int) -> Unit,
  onSelectTool: (AnnotationTool) -> Unit,
  onSelectWidth: (Float) -> Unit,
  onCycleOpacity: () -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onClearPage: () -> Unit,
  onCycleDockPosition: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVertical = preferences.dockPosition != DockPosition.BOTTOM
  val usesPenWidth = preferences.activeTool == AnnotationTool.PEN ||
    preferences.activeTool == AnnotationTool.UNDERLINE_STRAIGHT ||
    preferences.activeTool == AnnotationTool.RECTANGLE_BOX

  val isTranslucentTool = preferences.activeTool == AnnotationTool.HIGHLIGHTER_FREE ||
    preferences.activeTool == AnnotationTool.HIGHLIGHTER_STRAIGHT ||
    preferences.activeTool == AnnotationTool.RECTANGLE_BOX

  val widthPresets = if (usesPenWidth) {
    listOf(0.0028f to 6.dp, 0.0048f to 10.dp, 0.0082f to 14.dp)
  } else {
    listOf(0.020f to 8.dp, 0.032f to 13.dp, 0.048f to 18.dp)
  }
  val currentWidth = if (usesPenWidth) preferences.penWidthNorm else preferences.highlighterWidthNorm

  Surface(
    shape = RoundedCornerShape(22.dp),
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
    tonalElevation = 8.dp,
    shadowElevation = 10.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    modifier = modifier,
  ) {
    if (!isVertical) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      ) {
        // Row 1: Mode toggle + 7 instant color swatches + undo/redo + dock position
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
          ModeTogglePill(
            isAnnotationMode = isAnnotationMode,
            activeColor = Color(preferences.activeColorArgb),
            onClick = onToggleAnnotationMode,
          )

          VerticalDivider(modifier = Modifier.height(26.dp))

          LumenMarkerPalette.colors.forEach { option ->
            ColorSwatchCircle(
              color = option.color,
              selected = isAnnotationMode &&
                preferences.activeTool != AnnotationTool.ERASER &&
                preferences.activeColorArgb == option.argb,
              onClick = { onSelectColor(option.argb) },
            )
          }

          VerticalDivider(modifier = Modifier.height(26.dp))

          IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(36.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Deshacer", modifier = Modifier.size(20.dp))
          }
          IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(36.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Rehacer", modifier = Modifier.size(20.dp))
          }
          IconButton(onClick = onCycleDockPosition, modifier = Modifier.size(36.dp)) {
            Icon(
              Icons.Rounded.OpenWith,
              contentDescription = "Mover barra (abajo/derecha/izquierda)",
              modifier = Modifier.size(19.dp),
            )
          }
        }

        // Row 2: Tools + Thickness + Opacity + Clear
        AnimatedVisibility(visible = isAnnotationMode) {
          Column {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Spacer(Modifier.height(6.dp))
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
              modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
              ToolButton(
                label = "Resaltar",
                icon = Icons.Rounded.BorderColor,
                selected = preferences.activeTool == AnnotationTool.HIGHLIGHTER_FREE,
                onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER_FREE) },
              )
              ToolButton(
                label = "Recto",
                icon = Icons.Rounded.HorizontalRule,
                selected = preferences.activeTool == AnnotationTool.HIGHLIGHTER_STRAIGHT,
                onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER_STRAIGHT) },
              )
              ToolButton(
                label = "Subrayar",
                icon = Icons.Rounded.FormatUnderlined,
                selected = preferences.activeTool == AnnotationTool.UNDERLINE_STRAIGHT,
                onClick = { onSelectTool(AnnotationTool.UNDERLINE_STRAIGHT) },
              )
              ToolButton(
                label = "Recuadro",
                icon = Icons.Rounded.CropSquare,
                selected = preferences.activeTool == AnnotationTool.RECTANGLE_BOX,
                onClick = { onSelectTool(AnnotationTool.RECTANGLE_BOX) },
              )
              ToolButton(
                label = "Lápiz",
                icon = Icons.Rounded.Edit,
                selected = preferences.activeTool == AnnotationTool.PEN,
                onClick = { onSelectTool(AnnotationTool.PEN) },
              )
              ToolButton(
                label = "Borrar",
                icon = Icons.Rounded.AutoFixNormal,
                selected = preferences.activeTool == AnnotationTool.ERASER,
                onClick = { onSelectTool(AnnotationTool.ERASER) },
              )
              ToolButton(
                label = "Nota",
                icon = Icons.AutoMirrored.Rounded.StickyNote2,
                selected = preferences.activeTool == AnnotationTool.STICKY_NOTE,
                onClick = { onSelectTool(AnnotationTool.STICKY_NOTE) },
              )
              ToolButton(
                label = "Texto",
                icon = Icons.Rounded.Title,
                selected = preferences.activeTool == AnnotationTool.TEXT_BOX,
                onClick = { onSelectTool(AnnotationTool.TEXT_BOX) },
              )
              ToolButton(
                label = "Firma",
                icon = Icons.Rounded.Gesture,
                selected = preferences.activeTool == AnnotationTool.SIGNATURE,
                onClick = { onSelectTool(AnnotationTool.SIGNATURE) },
              )

              if (preferences.activeTool != AnnotationTool.ERASER &&
                preferences.activeTool != AnnotationTool.STICKY_NOTE &&
                preferences.activeTool != AnnotationTool.TEXT_BOX &&
                preferences.activeTool != AnnotationTool.SIGNATURE
              ) {
                VerticalDivider(modifier = Modifier.height(24.dp))
                widthPresets.forEach { (normWidth, dotSize) ->
                  val selected = abs(currentWidth - normWidth) < (if (usesPenWidth) 0.0012f else 0.007f)
                  Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                      .size(32.dp)
                      .clip(CircleShape)
                      .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                      )
                      .clickable { onSelectWidth(normWidth) },
                  ) {
                    Box(
                      modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(Color(preferences.activeColorArgb))
                        .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), CircleShape),
                    )
                  }
                }
              }

              if (isTranslucentTool) {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onCycleOpacity),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                  ) {
                    Icon(Icons.Rounded.Opacity, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                      "${(preferences.highlighterAlpha * 100).roundToInt()}%",
                      style = MaterialTheme.typography.labelSmall,
                    )
                  }
                }
              }

              VerticalDivider(modifier = Modifier.height(24.dp))
              IconButton(onClick = onClearPage, modifier = Modifier.size(34.dp)) {
                Icon(
                  Icons.Rounded.DeleteSweep,
                  contentDescription = "Borrar marcas de esta página",
                  tint = MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
        }
      }
    } else {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 8.dp, vertical = 10.dp),
      ) {
        IconButton(
          onClick = onToggleAnnotationMode,
          modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(
              if (isAnnotationMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
          Icon(
            imageVector = if (isAnnotationMode) Icons.Rounded.Draw else Icons.Rounded.PanTool,
            contentDescription = if (isAnnotationMode) "Modo marcado" else "Modo lectura",
            tint = if (isAnnotationMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
          )
        }

        HorizontalDivider(modifier = Modifier.width(28.dp))

        LumenMarkerPalette.colors.forEach { option ->
          ColorSwatchCircle(
            color = option.color,
            selected = isAnnotationMode &&
              preferences.activeTool != AnnotationTool.ERASER &&
              preferences.activeColorArgb == option.argb,
            onClick = { onSelectColor(option.argb) },
          )
        }

        if (isAnnotationMode) {
          HorizontalDivider(modifier = Modifier.width(28.dp))

          CompactToolIcon(
            icon = Icons.Rounded.BorderColor,
            contentDescription = "Resaltador libre",
            selected = preferences.activeTool == AnnotationTool.HIGHLIGHTER_FREE,
            onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER_FREE) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.HorizontalRule,
            contentDescription = "Resaltador recto",
            selected = preferences.activeTool == AnnotationTool.HIGHLIGHTER_STRAIGHT,
            onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER_STRAIGHT) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.FormatUnderlined,
            contentDescription = "Subrayado recto",
            selected = preferences.activeTool == AnnotationTool.UNDERLINE_STRAIGHT,
            onClick = { onSelectTool(AnnotationTool.UNDERLINE_STRAIGHT) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.CropSquare,
            contentDescription = "Recuadro",
            selected = preferences.activeTool == AnnotationTool.RECTANGLE_BOX,
            onClick = { onSelectTool(AnnotationTool.RECTANGLE_BOX) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.Edit,
            contentDescription = "Lápiz",
            selected = preferences.activeTool == AnnotationTool.PEN,
            onClick = { onSelectTool(AnnotationTool.PEN) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.AutoFixNormal,
            contentDescription = "Borrador",
            selected = preferences.activeTool == AnnotationTool.ERASER,
            onClick = { onSelectTool(AnnotationTool.ERASER) },
          )
          CompactToolIcon(
            icon = Icons.AutoMirrored.Rounded.StickyNote2,
            contentDescription = "Nota adhesiva",
            selected = preferences.activeTool == AnnotationTool.STICKY_NOTE,
            onClick = { onSelectTool(AnnotationTool.STICKY_NOTE) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.Title,
            contentDescription = "Cuadro de texto",
            selected = preferences.activeTool == AnnotationTool.TEXT_BOX,
            onClick = { onSelectTool(AnnotationTool.TEXT_BOX) },
          )
          CompactToolIcon(
            icon = Icons.Rounded.Gesture,
            contentDescription = "Firma guardada",
            selected = preferences.activeTool == AnnotationTool.SIGNATURE,
            onClick = { onSelectTool(AnnotationTool.SIGNATURE) },
          )

          if (isTranslucentTool) {
            IconButton(onClick = onCycleOpacity, modifier = Modifier.size(34.dp)) {
              Icon(Icons.Rounded.Opacity, contentDescription = "Cambiar opacidad", modifier = Modifier.size(18.dp))
            }
          }

          HorizontalDivider(modifier = Modifier.width(28.dp))

          IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(34.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Deshacer", modifier = Modifier.size(18.dp))
          }
          IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(34.dp)) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Rehacer", modifier = Modifier.size(18.dp))
          }
          IconButton(onClick = onClearPage, modifier = Modifier.size(34.dp)) {
            Icon(
              Icons.Rounded.DeleteSweep,
              contentDescription = "Limpiar página",
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        HorizontalDivider(modifier = Modifier.width(28.dp))
        IconButton(onClick = onCycleDockPosition, modifier = Modifier.size(34.dp)) {
          Icon(Icons.Rounded.OpenWith, contentDescription = "Mover barra", modifier = Modifier.size(18.dp))
        }
      }
    }
  }
}

@Composable
private fun ModeTogglePill(
  isAnnotationMode: Boolean,
  activeColor: Color,
  onClick: () -> Unit,
) {
  Surface(
    color = if (isAnnotationMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
      Icon(
        imageVector = if (isAnnotationMode) Icons.Rounded.Draw else Icons.Rounded.PanTool,
        contentDescription = null,
        tint = if (isAnnotationMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(17.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = if (isAnnotationMode) "Marcando" else "Lectura",
        style = MaterialTheme.typography.labelLarge,
        color = if (isAnnotationMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
      )
      if (isAnnotationMode) {
        Spacer(Modifier.width(6.dp))
        Box(
          modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(activeColor)
            .border(1.dp, MaterialTheme.colorScheme.onPrimary, CircleShape),
        )
      }
    }
  }
}

@Composable
private fun ColorSwatchCircle(
  color: Color,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Box(
    contentAlignment = Alignment.Center,
    modifier = Modifier
      .size(if (selected) 34.dp else 30.dp)
      .clip(CircleShape)
      .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent)
      .clickable(onClick = onClick),
  ) {
    Box(
      modifier = Modifier
        .size(if (selected) 24.dp else 22.dp)
        .clip(CircleShape)
        .background(color)
        .border(
          width = if (selected) 2.5.dp else 1.dp,
          color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.25f),
          shape = CircleShape,
        ),
    )
  }
}

@Composable
private fun ToolButton(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
    shape = RoundedCornerShape(10.dp),
    modifier = Modifier
      .clip(RoundedCornerShape(10.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (selected) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(4.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.onSurface
        },
      )
    }
  }
}

@Composable
private fun CompactToolIcon(
  icon: ImageVector,
  contentDescription: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  IconButton(
    onClick = onClick,
    modifier = Modifier
      .size(36.dp)
      .clip(CircleShape)
      .background(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
      ),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      tint = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
      } else {
        MaterialTheme.colorScheme.onSurfaceVariant
      },
      modifier = Modifier.size(19.dp),
    )
  }
}
