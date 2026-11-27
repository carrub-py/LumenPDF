package com.lumenpdf.reader.pdf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.lumenpdf.reader.model.ReadingTheme

object PdfColorFilters {

  /**
   * Returns a GPU-accelerated ColorFilter applied directly when drawing PDF pages.
   * Zero extra bitmap allocations!
   */
  fun forTheme(theme: ReadingTheme): ColorFilter? = when (theme) {
    ReadingTheme.NORMAL -> null

    // Warm antique paper tone: gently reduces harsh blue wavelengths
    ReadingTheme.SEPIA -> ColorFilter.colorMatrix(
      ColorMatrix(
        floatArrayOf(
          0.98f, 0.04f, 0.00f, 0f, 4f,
          0.02f, 0.91f, 0.00f, 0f, 0f,
          0.00f, 0.02f, 0.78f, 0f, -6f,
          0.00f, 0.00f, 0.00f, 1f, 0f,
        ),
      ),
    )

    // Soft dark-charcoal night mode (inverted luminance, gentle warm white text)
    ReadingTheme.NIGHT -> ColorFilter.colorMatrix(
      ColorMatrix(
        floatArrayOf(
          -0.84f, 0.00f, 0.00f, 0f, 232f,
          0.00f, -0.84f, 0.00f, 0f, 230f,
          0.00f, 0.00f, -0.82f, 0f, 224f,
          0.00f, 0.00f, 0.00f, 1f, 0f,
        ),
      ),
    )

    // Reduced glare / soft matte gray paper for bright indoor environments
    ReadingTheme.LOW_CONTRAST -> ColorFilter.colorMatrix(
      ColorMatrix(
        floatArrayOf(
          0.86f, 0.00f, 0.00f, 0f, 22f,
          0.00f, 0.86f, 0.00f, 0f, 22f,
          0.00f, 0.00f, 0.84f, 0f, 20f,
          0.00f, 0.00f, 0.00f, 1f, 0f,
        ),
      ),
    )
  }

  fun readerCanvasBackground(theme: ReadingTheme): Color = when (theme) {
    ReadingTheme.NORMAL -> Color(0xFFE4E6EC)
    ReadingTheme.SEPIA -> Color(0xFFDFD5C0)
    ReadingTheme.NIGHT -> Color(0xFF0C0E13)
    ReadingTheme.LOW_CONTRAST -> Color(0xFFD2D4D8)
  }

  fun pagePlaceholderColor(theme: ReadingTheme): Color = when (theme) {
    ReadingTheme.NORMAL -> Color(0xFFFFFFFF)
    ReadingTheme.SEPIA -> Color(0xFFF6EFE0)
    ReadingTheme.NIGHT -> Color(0xFF1A1D24)
    ReadingTheme.LOW_CONTRAST -> Color(0xFFEAECF0)
  }
}
