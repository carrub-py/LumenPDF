package com.lumenpdf.reader.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lumenpdf.reader.model.OrientationLock
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.pdf.AnnotationGeometry

/**
 * Applies reader window brightness, keep-screen-on, orientation lock, and immersive fullscreen
 * directly to the hosting Activity Window without needing Android WRITE_SETTINGS permission.
 * Automatically restores normal tablet settings when leaving the reader.
 */
@Composable
fun ReaderWindowEffects(
  preferences: ReaderPreferences,
  immersiveFullscreen: Boolean,
) {
  val context = LocalContext.current
  val activity = context.findActivity() ?: return

  // Apply brightness, keep screen on, and orientation lock reactively
  LaunchedEffect(
    preferences.useSystemBrightness,
    preferences.customBrightness,
    preferences.keepScreenOn,
    preferences.orientationLock,
  ) {
    val window = activity.window
    val attrs = window.attributes
    attrs.screenBrightness = if (preferences.useSystemBrightness) {
      WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    } else {
      AnnotationGeometry.clampWindowBrightness(preferences.customBrightness)
    }
    window.attributes = attrs

    if (preferences.keepScreenOn) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    activity.requestedOrientation = when (preferences.orientationLock) {
      OrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
      OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
  }

  // Toggle system bars for distraction-free reading
  LaunchedEffect(immersiveFullscreen) {
    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (immersiveFullscreen) {
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  // Cleanly restore tablet defaults on exit
  DisposableEffect(activity) {
    onDispose {
      val window = activity.window
      val attrs = window.attributes
      attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
      window.attributes = attrs
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      val controller = WindowCompat.getInsetsController(window, window.decorView)
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
