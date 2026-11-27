package com.lumenpdf.reader.ui.theme

import androidx.compose.ui.graphics.Color

// Light editorial paper palette
val LightBackground = Color(0xFFF6F4EE)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFECE8DD)
val LightPrimary = Color(0xFF2B4C8C)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFD9E4FF)
val LightOnPrimaryContainer = Color(0xFF0E234E)
val LightSecondary = Color(0xFFB56E00)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFFFE5B8)
val LightOnSecondaryContainer = Color(0xFF3A2000)
val LightTertiary = Color(0xFF2B6E63)
val LightOnBackground = Color(0xFF1A1D24)
val LightOnSurface = Color(0xFF1A1D24)
val LightOnSurfaceVariant = Color(0xFF565B68)
val LightOutline = Color(0xFFD4CFC2)

// Dark midnight slate palette (super comfortable for tablet reading)
val DarkBackground = Color(0xFF0F131B)
val DarkSurface = Color(0xFF171D29)
val DarkSurfaceVariant = Color(0xFF21293A)
val DarkPrimary = Color(0xFFF5BA4B)
val DarkOnPrimary = Color(0xFF251800)
val DarkPrimaryContainer = Color(0xFF4B3507)
val DarkOnPrimaryContainer = Color(0xFFFFDF9E)
val DarkSecondary = Color(0xFF94B4FF)
val DarkOnSecondary = Color(0xFF0B2352)
val DarkSecondaryContainer = Color(0xFF213764)
val DarkOnSecondaryContainer = Color(0xFFD8E4FF)
val DarkTertiary = Color(0xFF6DD4C0)
val DarkOnBackground = Color(0xFFECEFF6)
val DarkOnSurface = Color(0xFFECEFF6)
val DarkOnSurfaceVariant = Color(0xFFA0A9BC)
val DarkOutline = Color(0xFF2E384D)

data class MarkerColorOption(
  val name: String,
  val argb: Int,
) {
  val color: Color get() = Color(argb)
}

object LumenMarkerPalette {
  val colors: List<MarkerColorOption> = listOf(
    MarkerColorOption("Amarillo", 0xFFFFEB3B.toInt()),
    MarkerColorOption("Verde", 0xFF69F0AE.toInt()),
    MarkerColorOption("Celeste", 0xFF40C4FF.toInt()),
    MarkerColorOption("Rosa", 0xFFFF80AB.toInt()),
    MarkerColorOption("Naranja", 0xFFFFAB40.toInt()),
    MarkerColorOption("Violeta", 0xFFCE93D8.toInt()),
    MarkerColorOption("Rojo", 0xFFFF5252.toInt()),
  )

  val collectionColors: List<Int> = listOf(
    0xFF4F7DF3.toInt(),
    0xFFF5A623.toInt(),
    0xFF2BB673.toInt(),
    0xFFE85D75.toInt(),
    0xFF9B6BFF.toInt(),
    0xFF26B6C6.toInt(),
  )
}
