package com.lumenpdf.reader.data

import android.content.Context
import android.content.SharedPreferences
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.DockPosition
import com.lumenpdf.reader.model.OrientationLock
import com.lumenpdf.reader.model.ReaderPreferences
import com.lumenpdf.reader.model.ReadingMode
import com.lumenpdf.reader.model.ReadingTheme
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ReaderPreferencesStore(context: Context) {

  private val prefs: SharedPreferences =
    context.getSharedPreferences("lumen_reader_prefs", Context.MODE_PRIVATE)

  private val _state = MutableStateFlow(load())
  val state: StateFlow<ReaderPreferences> = _state.asStateFlow()

  private fun load(): ReaderPreferences {
    val darkModeInt = prefs.getInt(KEY_APP_DARK_MODE, -1)
    return ReaderPreferences(
      useSystemBrightness = prefs.getBoolean(KEY_USE_SYSTEM_BRIGHTNESS, false),
      customBrightness = prefs.getFloat(KEY_CUSTOM_BRIGHTNESS, 0.65f).coerceIn(0.01f, 1.0f),
      extraDimAlpha = prefs.getFloat(KEY_EXTRA_DIM_ALPHA, 0f).coerceIn(0f, 0.72f),
      warmFilterAlpha = prefs.getFloat(KEY_WARM_FILTER_ALPHA, 0f).coerceIn(0f, 0.42f),
      readingTheme = enumOrDefault(prefs.getString(KEY_READING_THEME, null), ReadingTheme.NORMAL),
      readingMode = enumOrDefault(prefs.getString(KEY_READING_MODE, null), ReadingMode.VERTICAL_SCROLL),
      keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
      swipeBrightnessEnabled = prefs.getBoolean(KEY_SWIPE_BRIGHTNESS, true),
      cropMarginsEnabled = prefs.getBoolean(KEY_CROP_MARGINS, false),
      volumeKeysPageTurn = prefs.getBoolean(KEY_VOLUME_KEYS_TURN, true),
      orientationLock = enumOrDefault(prefs.getString(KEY_ORIENTATION_LOCK, null), OrientationLock.AUTO),
      dockPosition = enumOrDefault(prefs.getString(KEY_DOCK_POSITION, null), DockPosition.BOTTOM),
      activeTool = enumOrDefault(prefs.getString(KEY_ACTIVE_TOOL, null), AnnotationTool.HIGHLIGHTER_FREE),
      activeColorArgb = prefs.getInt(KEY_ACTIVE_COLOR, LumenMarkerPalette.colors.first().argb),
      highlighterWidthNorm = prefs.getFloat(KEY_HIGHLIGHTER_WIDTH, 0.030f).coerceIn(0.014f, 0.065f),
      highlighterAlpha = prefs.getFloat(KEY_HIGHLIGHTER_ALPHA, 0.44f).coerceIn(0.22f, 0.68f),
      penWidthNorm = prefs.getFloat(KEY_PEN_WIDTH, 0.0045f).coerceIn(0.002f, 0.015f),
      autoScrollSpeedPxPerSec = prefs.getFloat(KEY_AUTOSCROLL_SPEED, 75f).coerceIn(25f, 260f),
      ttsSpeechRate = prefs.getFloat(KEY_TTS_RATE, 1.0f).coerceIn(0.75f, 1.75f),
      appDarkMode = when (darkModeInt) {
        1 -> true
        0 -> false
        else -> null
      },
      linkedDriveSyncUri = prefs.getString(KEY_LINKED_DRIVE_URI, null),
      linkedDriveSyncName = prefs.getString(KEY_LINKED_DRIVE_NAME, null),
      linkedDrivePdfFolderUri = prefs.getString(KEY_LINKED_DRIVE_PDF_FOLDER_URI, null),
      linkedDrivePdfFolderName = prefs.getString(KEY_LINKED_DRIVE_PDF_FOLDER_NAME, null),
      autoSyncOnOpen = prefs.getBoolean(KEY_AUTO_SYNC_ON_OPEN, true),
      lastDriveSyncAt = prefs.getLong(KEY_LAST_DRIVE_SYNC_AT, 0L),
      lastDriveSyncSummary = prefs.getString(KEY_LAST_DRIVE_SYNC_SUMMARY, null),
      lastWifiHost = prefs.getString(KEY_LAST_WIFI_HOST, null),
      lastWifiPort = prefs.getInt(KEY_LAST_WIFI_PORT, 47833),
      lastWifiPin = prefs.getString(KEY_LAST_WIFI_PIN, null),
      lastWifiDeviceName = prefs.getString(KEY_LAST_WIFI_DEVICE_NAME, null),
      savedSignatureJson = prefs.getString(KEY_SAVED_SIGNATURE_JSON, null),
    )
  }

  fun update(transform: (ReaderPreferences) -> ReaderPreferences) {
    val updated = transform(_state.value).let { p ->
      p.copy(
        customBrightness = AnnotationGeometry.clampWindowBrightness(p.customBrightness),
        extraDimAlpha = AnnotationGeometry.clampExtraDimAlpha(p.extraDimAlpha),
        warmFilterAlpha = AnnotationGeometry.clampWarmFilterAlpha(p.warmFilterAlpha),
        highlighterAlpha = AnnotationGeometry.clampHighlighterAlpha(p.highlighterAlpha),
        autoScrollSpeedPxPerSec = p.autoScrollSpeedPxPerSec.coerceIn(25f, 260f),
        ttsSpeechRate = p.ttsSpeechRate.coerceIn(0.75f, 1.75f),
      )
    }
    _state.value = updated
    prefs.edit()
      .putBoolean(KEY_USE_SYSTEM_BRIGHTNESS, updated.useSystemBrightness)
      .putFloat(KEY_CUSTOM_BRIGHTNESS, updated.customBrightness)
      .putFloat(KEY_EXTRA_DIM_ALPHA, updated.extraDimAlpha)
      .putFloat(KEY_WARM_FILTER_ALPHA, updated.warmFilterAlpha)
      .putString(KEY_READING_THEME, updated.readingTheme.name)
      .putString(KEY_READING_MODE, updated.readingMode.name)
      .putBoolean(KEY_KEEP_SCREEN_ON, updated.keepScreenOn)
      .putBoolean(KEY_SWIPE_BRIGHTNESS, updated.swipeBrightnessEnabled)
      .putBoolean(KEY_CROP_MARGINS, updated.cropMarginsEnabled)
      .putBoolean(KEY_VOLUME_KEYS_TURN, updated.volumeKeysPageTurn)
      .putString(KEY_ORIENTATION_LOCK, updated.orientationLock.name)
      .putString(KEY_DOCK_POSITION, updated.dockPosition.name)
      .putString(KEY_ACTIVE_TOOL, updated.activeTool.name)
      .putInt(KEY_ACTIVE_COLOR, updated.activeColorArgb)
      .putFloat(KEY_HIGHLIGHTER_WIDTH, updated.highlighterWidthNorm)
      .putFloat(KEY_HIGHLIGHTER_ALPHA, updated.highlighterAlpha)
      .putFloat(KEY_PEN_WIDTH, updated.penWidthNorm)
      .putFloat(KEY_AUTOSCROLL_SPEED, updated.autoScrollSpeedPxPerSec)
      .putFloat(KEY_TTS_RATE, updated.ttsSpeechRate)
      .putInt(
        KEY_APP_DARK_MODE,
        when (updated.appDarkMode) {
          true -> 1
          false -> 0
          null -> -1
        },
      )
      .putString(KEY_LINKED_DRIVE_URI, updated.linkedDriveSyncUri)
      .putString(KEY_LINKED_DRIVE_NAME, updated.linkedDriveSyncName)
      .putString(KEY_LINKED_DRIVE_PDF_FOLDER_URI, updated.linkedDrivePdfFolderUri)
      .putString(KEY_LINKED_DRIVE_PDF_FOLDER_NAME, updated.linkedDrivePdfFolderName)
      .putBoolean(KEY_AUTO_SYNC_ON_OPEN, updated.autoSyncOnOpen)
      .putLong(KEY_LAST_DRIVE_SYNC_AT, updated.lastDriveSyncAt)
      .putString(KEY_LAST_DRIVE_SYNC_SUMMARY, updated.lastDriveSyncSummary)
      .putString(KEY_LAST_WIFI_HOST, updated.lastWifiHost)
      .putInt(KEY_LAST_WIFI_PORT, updated.lastWifiPort)
      .putString(KEY_LAST_WIFI_PIN, updated.lastWifiPin)
      .putString(KEY_LAST_WIFI_DEVICE_NAME, updated.lastWifiDeviceName)
      .putString(KEY_SAVED_SIGNATURE_JSON, updated.savedSignatureJson)
      .apply()
  }

  private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
    if (name == null) return default
    return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
  }

  companion object {
    private const val KEY_USE_SYSTEM_BRIGHTNESS = "use_system_brightness"
    private const val KEY_CUSTOM_BRIGHTNESS = "custom_brightness"
    private const val KEY_EXTRA_DIM_ALPHA = "extra_dim_alpha"
    private const val KEY_WARM_FILTER_ALPHA = "warm_filter_alpha"
    private const val KEY_READING_THEME = "reading_theme"
    private const val KEY_READING_MODE = "reading_mode"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_SWIPE_BRIGHTNESS = "swipe_brightness"
    private const val KEY_CROP_MARGINS = "crop_margins"
    private const val KEY_VOLUME_KEYS_TURN = "volume_keys_turn"
    private const val KEY_ORIENTATION_LOCK = "orientation_lock"
    private const val KEY_DOCK_POSITION = "dock_position"
    private const val KEY_ACTIVE_TOOL = "active_tool"
    private const val KEY_ACTIVE_COLOR = "active_color"
    private const val KEY_HIGHLIGHTER_WIDTH = "highlighter_width"
    private const val KEY_HIGHLIGHTER_ALPHA = "highlighter_alpha"
    private const val KEY_PEN_WIDTH = "pen_width"
    private const val KEY_AUTOSCROLL_SPEED = "autoscroll_speed"
    private const val KEY_TTS_RATE = "tts_rate"
    private const val KEY_APP_DARK_MODE = "app_dark_mode"
    private const val KEY_LINKED_DRIVE_URI = "linked_drive_sync_uri"
    private const val KEY_LINKED_DRIVE_NAME = "linked_drive_sync_name"
    private const val KEY_LINKED_DRIVE_PDF_FOLDER_URI = "linked_drive_pdf_folder_uri"
    private const val KEY_LINKED_DRIVE_PDF_FOLDER_NAME = "linked_drive_pdf_folder_name"
    private const val KEY_AUTO_SYNC_ON_OPEN = "auto_sync_on_open"
    private const val KEY_LAST_DRIVE_SYNC_AT = "last_drive_sync_at"
    private const val KEY_LAST_DRIVE_SYNC_SUMMARY = "last_drive_sync_summary"
    private const val KEY_LAST_WIFI_HOST = "last_wifi_host"
    private const val KEY_LAST_WIFI_PORT = "last_wifi_port"
    private const val KEY_LAST_WIFI_PIN = "last_wifi_pin"
    private const val KEY_LAST_WIFI_DEVICE_NAME = "last_wifi_device_name"
    private const val KEY_SAVED_SIGNATURE_JSON = "saved_signature_json"
  }
}
