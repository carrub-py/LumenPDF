package com.lumenpdf.reader.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SwipeVertical
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumenpdf.reader.model.ComfortProfile
import com.lumenpdf.reader.model.OrientationLock
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.model.ReadingMode
import com.lumenpdf.reader.model.ReadingTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrightnessComfortSheet(
  preferences: ReaderPreferences,
  isAutoScrolling: Boolean,
  pomodoroMinutesSelected: Int,
  onDismiss: () -> Unit,
  onApplyProfile: (ComfortProfile) -> Unit,
  onBrightnessChange: (Float) -> Unit,
  onUseSystemBrightnessChange: (Boolean) -> Unit,
  onExtraDimChange: (Float) -> Unit,
  onWarmFilterChange: (Float) -> Unit,
  onThemeChange: (ReadingTheme) -> Unit,
  onReadingModeChange: (ReadingMode) -> Unit,
  onCropMarginsChange: (Boolean) -> Unit,
  onVolumeKeysChange: (Boolean) -> Unit,
  onKeepScreenOnChange: (Boolean) -> Unit,
  onSwipeBrightnessChange: (Boolean) -> Unit,
  onOrientationLockChange: (OrientationLock) -> Unit,
  onToggleAutoScroll: () -> Unit,
  onAutoScrollSpeedChange: (Float) -> Unit,
  onStartPomodoroMinutes: (Int) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Rounded.Brightness6,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.width(10.dp))
          Text(
            text = "Brillo, Vista y Herramientas",
            style = MaterialTheme.typography.titleLarge,
          )
        }
        Surface(
          color = MaterialTheme.colorScheme.primaryContainer,
          shape = RoundedCornerShape(10.dp),
        ) {
          Text(
            text = if (preferences.useSystemBrightness) {
              "Auto"
            } else {
              "${(preferences.customBrightness * 100).roundToInt()}%"
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }

      // 1-Tap Comfort Profiles
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text("Perfiles rápidos (1 toque)", style = MaterialTheme.typography.titleSmall)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ProfileChip(
            label = "Día",
            icon = Icons.Rounded.WbSunny,
            onClick = { onApplyProfile(ComfortProfile.DAY) },
            modifier = Modifier.weight(1f),
          )
          ProfileChip(
            label = "Cálida",
            icon = Icons.Rounded.WbTwilight,
            onClick = { onApplyProfile(ComfortProfile.WARM) },
            modifier = Modifier.weight(1f),
          )
          ProfileChip(
            label = "Noche",
            icon = Icons.Rounded.Bedtime,
            onClick = { onApplyProfile(ComfortProfile.NIGHT) },
            modifier = Modifier.weight(1f),
          )
          ProfileChip(
            label = "Estudio",
            icon = Icons.Rounded.School,
            onClick = { onApplyProfile(ComfortProfile.STUDY) },
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Brightness + Warm Filter + Extra Dim Card
      Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Brillo de lectura", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                "Brillo del sistema",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(Modifier.width(8.dp))
              Switch(
                checked = preferences.useSystemBrightness,
                onCheckedChange = onUseSystemBrightnessChange,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              Icons.Rounded.BrightnessLow,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
            Slider(
              value = preferences.customBrightness,
              onValueChange = onBrightnessChange,
              valueRange = 0.01f..1.0f,
              modifier = Modifier.weight(1f),
            )
            Icon(
              Icons.Rounded.BrightnessHigh,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(22.dp),
            )
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

          // Warm Blue-Light Filter
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Rounded.WbTwilight,
                contentDescription = null,
                tint = Color(0xFFFF9800),
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Column {
                Text("Filtro cálido (anti luz azul)", style = MaterialTheme.typography.titleSmall)
                Text(
                  "Tinte ámbar suave para descansar la vista en sesiones largas",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Text(
              text = "${(preferences.warmFilterAlpha / 0.42f * 100f).roundToInt()}%",
              style = MaterialTheme.typography.labelMedium,
              color = Color(0xFFFF9800),
            )
          }
          Slider(
            value = preferences.warmFilterAlpha,
            onValueChange = onWarmFilterChange,
            valueRange = 0f..0.42f,
          )

          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

          // Extra Dim ("Ultra Tenue")
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Rounded.Brightness4,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Column {
                Text("Filtro Ultra Tenue (a oscuras)", style = MaterialTheme.typography.titleSmall)
                Text(
                  "Oscurece más allá del mínimo físico de la Redmi Pad",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Text(
              text = "${(preferences.extraDimAlpha / 0.72f * 100f).roundToInt()}%",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
          Slider(
            value = preferences.extraDimAlpha,
            onValueChange = onExtraDimChange,
            valueRange = 0f..0.72f,
          )
        }
      }

      // Reading Color Theme Selector
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tono de página", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ReadingThemeOption(
            theme = ReadingTheme.NORMAL,
            swatchBg = Color(0xFFFFFFFF),
            swatchText = Color(0xFF1A1D24),
            selected = preferences.readingTheme == ReadingTheme.NORMAL,
            onClick = { onThemeChange(ReadingTheme.NORMAL) },
            modifier = Modifier.weight(1f),
          )
          ReadingThemeOption(
            theme = ReadingTheme.SEPIA,
            swatchBg = Color(0xFFF5ECD7),
            swatchText = Color(0xFF42321C),
            selected = preferences.readingTheme == ReadingTheme.SEPIA,
            onClick = { onThemeChange(ReadingTheme.SEPIA) },
            modifier = Modifier.weight(1f),
          )
          ReadingThemeOption(
            theme = ReadingTheme.NIGHT,
            swatchBg = Color(0xFF1A1E26),
            swatchText = Color(0xFFE6E9F0),
            selected = preferences.readingTheme == ReadingTheme.NIGHT,
            onClick = { onThemeChange(ReadingTheme.NIGHT) },
            modifier = Modifier.weight(1f),
          )
          ReadingThemeOption(
            theme = ReadingTheme.LOW_CONTRAST,
            swatchBg = Color(0xFFE3E5E9),
            swatchText = Color(0xFF2B2F38),
            selected = preferences.readingTheme == ReadingTheme.LOW_CONTRAST,
            onClick = { onThemeChange(ReadingTheme.LOW_CONTRAST) },
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Page Layout Mode
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Modo de lectura", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ReadingMode.entries.forEach { mode ->
            val icon = when (mode) {
              ReadingMode.VERTICAL_SCROLL -> Icons.Rounded.ViewAgenda
              ReadingMode.HORIZONTAL_PAGE -> Icons.Rounded.ViewCarousel
              ReadingMode.DOUBLE_PAGE -> Icons.Rounded.ViewColumn
            }
            FilterChip(
              selected = preferences.readingMode == mode,
              onClick = { onReadingModeChange(mode) },
              label = { Text(mode.label) },
              leadingIcon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // Auto-Scroll Hands-Free Card (works in Continuous mode)
      Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Auto-scroll manos libres", style = MaterialTheme.typography.titleSmall)
              Text(
                "Desplaza suavemente hacia abajo en modo Continuo",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            FilledTonalButton(
              onClick = {
                onToggleAutoScroll()
                onDismiss()
              },
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text(if (isAutoScrolling) "Detener" else "Iniciar")
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lento", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
              value = preferences.autoScrollSpeedPxPerSec,
              onValueChange = onAutoScrollSpeedChange,
              valueRange = 25f..260f,
              modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            )
            Text("Rápido", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }

      // Pomodoro Study Timer
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(8.dp))
          Text("Temporizador de lectura (Pomodoro)", style = MaterialTheme.typography.titleSmall)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(0 to "Off", 15 to "15 m", 25 to "25 m", 45 to "45 m", 60 to "60 m").forEach { (mins, label) ->
            FilterChip(
              selected = pomodoroMinutesSelected == mins,
              onClick = { onStartPomodoroMinutes(mins) },
              label = { Text(label) },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // Orientation Lock
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Rounded.ScreenRotation,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.width(8.dp))
          Text("Orientación de pantalla", style = MaterialTheme.typography.titleSmall)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OrientationLock.entries.forEach { lock ->
            FilterChip(
              selected = preferences.orientationLock == lock,
              onClick = { onOrientationLockChange(lock) },
              label = { Text(lock.label) },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

      TogglePreferenceRow(
        icon = Icons.Rounded.Crop,
        title = "Recorte automático de márgenes blancos",
        subtitle = "Agranda el contenido aprovechando toda la pantalla de la tablet",
        checked = preferences.cropMarginsEnabled,
        onCheckedChange = onCropMarginsChange,
      )

      TogglePreferenceRow(
        icon = Icons.AutoMirrored.Rounded.VolumeUp,
        title = "Pasar páginas con botones de volumen",
        subtitle = "Subir/Bajar volumen en el borde de la Redmi Pad cambia de página",
        checked = preferences.volumeKeysPageTurn,
        onCheckedChange = onVolumeKeysChange,
      )

      TogglePreferenceRow(
        icon = Icons.Rounded.SwipeVertical,
        title = "Gesto rápido de brillo en borde izquierdo",
        subtitle = "Deslizá arriba/abajo sobre el margen izquierdo mientras leés",
        checked = preferences.swipeBrightnessEnabled,
        onCheckedChange = onSwipeBrightnessChange,
      )

      TogglePreferenceRow(
        icon = Icons.Rounded.Visibility,
        title = "Mantener pantalla encendida",
        subtitle = "Evita que la Redmi Pad se apague mientras leés",
        checked = preferences.keepScreenOn,
        onCheckedChange = onKeepScreenOnChange,
      )

      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun ProfileChip(
  label: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
    modifier = modifier
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.height(4.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
      )
    }
  }
}

@Composable
private fun ReadingThemeOption(
  theme: ReadingTheme,
  swatchBg: Color,
  swatchText: Color,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = swatchBg,
    border = BorderStroke(
      width = if (selected) 2.5.dp else 1.dp,
      color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
    ),
    modifier = modifier
      .height(64.dp)
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(6.dp),
    ) {
      Text(
        text = "Aa",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = swatchText,
      )
      Text(
        text = theme.label,
        style = MaterialTheme.typography.labelSmall,
        color = swatchText.copy(alpha = 0.85f),
      )
    }
  }
}

@Composable
private fun TogglePreferenceRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(36.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(18.dp),
      )
    }
    Spacer(Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
      Text(
        subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.width(8.dp))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
