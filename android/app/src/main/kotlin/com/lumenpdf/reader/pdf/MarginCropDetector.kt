package com.lumenpdf.reader.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.lumenpdf.reader.model.ContentCropInsets

/**
 * Detects blank white outer margins on rendered PDF pages so "Recorte de márgenes"
 * makes dense textbooks and papers appear significantly larger on Redmi Pad screens.
 */
object MarginCropDetector {

  fun detectFromBitmap(bitmap: Bitmap): ContentCropInsets {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 40 || h < 40) return ContentCropInsets()

    val step = (minOf(w, h) / 90).coerceIn(2, 6)
    var minX = w
    var maxX = 0
    var minY = h
    var maxY = 0
    var foundInk = false

    var y = 0
    while (y < h) {
      var x = 0
      while (x < w) {
        val px = bitmap.getPixel(x, y)
        val r = Color.red(px)
        val g = Color.green(px)
        val b = Color.blue(px)
        // Anything meaningfully darker than bright white paper counts as content
        if (r < 242 || g < 242 || b < 242) {
          foundInk = true
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
        x += step
      }
      y += step
    }

    if (!foundInk || maxX <= minX || maxY <= minY) return ContentCropInsets()
    return computeCropInsetsFromBounds(
      minX = minX,
      minY = minY,
      maxX = maxX,
      maxY = maxY,
      width = w,
      height = h,
    )
  }

  fun computeCropInsetsFromBounds(
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
    width: Int,
    height: Int,
    paddingFraction: Float = 0.024f,
  ): ContentCropInsets {
    if (width <= 0 || height <= 0) return ContentCropInsets()
    val rawLeft = (minX.toFloat() / width.toFloat() - paddingFraction).coerceIn(0f, 0.22f)
    val rawRight = (1f - (maxX.toFloat() / width.toFloat()) - paddingFraction).coerceIn(0f, 0.22f)
    val rawTop = (minY.toFloat() / height.toFloat() - paddingFraction).coerceIn(0f, 0.16f)
    val rawBottom = (1f - (maxY.toFloat() / height.toFloat()) - paddingFraction).coerceIn(0f, 0.16f)
    // Use symmetric minimum horizontal inset so pages stay cleanly centered
    val symmetricX = minOf(rawLeft, rawRight)
    return ContentCropInsets(
      leftFraction = symmetricX,
      topFraction = rawTop,
      rightFraction = symmetricX,
      bottomFraction = rawBottom,
    )
  }
}
