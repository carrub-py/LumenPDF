package com.lumenpdf.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lumenpdf.reader.ui.theme.LumenPDFTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

  private val pendingOpenDocId = MutableStateFlow<String?>(null)
  private val pendingAnkiImportUri = MutableStateFlow<Uri?>(null)

  /**
   * Optional handler registered while the PDF reader is active with volume-key page turning enabled.
   * Receives +1 for Volume Down (next page) and -1 for Volume Up (previous page).
   * Returns true if the event was consumed.
   */
  var volumeKeyPageTurnHandler: ((Int) -> Boolean)? = null
  private var volumeKeyConsumedDown = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    if (savedInstanceState == null) {
      handleIncomingIntent(intent)
    }

    val app = application as LumenPdfApp

    setContent {
      val prefs by app.preferencesStore.state.collectAsStateWithLifecycle()
      val openDocId by pendingOpenDocId.collectAsStateWithLifecycle()
      val pendingAnkiUri by pendingAnkiImportUri.collectAsStateWithLifecycle()
      val useDark = prefs.appDarkMode ?: isSystemInDarkTheme()

      LumenPDFTheme(darkTheme = useDark) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          LumenNavigation(
            pendingOpenDocId = openDocId,
            onConsumedPendingOpen = { pendingOpenDocId.value = null },
            pendingAnkiImportUri = pendingAnkiUri,
            onConsumedPendingAnki = { pendingAnkiImportUri.value = null },
          )
        }
      }
    }
  }

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    val handler = volumeKeyPageTurnHandler
    if (handler != null && (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
      if (event.action == KeyEvent.ACTION_DOWN) {
        val direction = if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1
        val consumed = handler(direction)
        volumeKeyConsumedDown = consumed
        if (consumed) return true
      } else if (event.action == KeyEvent.ACTION_UP && volumeKeyConsumedDown) {
        volumeKeyConsumedDown = false
        // Consume matching UP event so system volume HUD doesn't pop up
        return true
      }
    }
    return super.dispatchKeyEvent(event)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent?.action != Intent.ACTION_VIEW) return
    val uri: Uri = intent.data ?: return
    val mime = intent.type.orEmpty().lowercase()
    val pathHint = uri.toString().lowercase()
    if (pathHint.endsWith(".apkg") ||
      pathHint.endsWith(".colpkg") ||
      mime.contains("apkg") ||
      mime.contains("colpkg") ||
      mime.contains("anki")
    ) {
      pendingAnkiImportUri.value = uri
      return
    }
    val app = application as LumenPdfApp
    lifecycleScope.launch {
      val detectedAnki = withContext(Dispatchers.IO) {
        isLikelyAnkiPackageUri(uri, mime)
      }
      if (detectedAnki) {
        pendingAnkiImportUri.value = uri
      } else {
        app.repository.importPdfUri(
          uri = uri,
          forceLocalCopy = true,
          mimeHint = mime,
        ).onSuccess { doc ->
          pendingOpenDocId.value = doc.id
        }
      }
    }
  }

  /**
   * Detects `.apkg` / `.colpkg` files even when opened from Downloads/Telegram/WhatsApp
   * via opaque `content://.../document/1234` URIs with `application/octet-stream` or `application/zip`.
   */
  private fun isLikelyAnkiPackageUri(uri: Uri, mimeLower: String): Boolean {
    var displayName = ""
    if (uri.scheme == "content") {
      runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && !c.isNull(idx)) displayName = c.getString(idx).orEmpty().lowercase()
          }
        }
      }
    }
    if (displayName.endsWith(".apkg") || displayName.endsWith(".colpkg")) return true
    if (displayName.endsWith(".pdf") ||
      displayName.endsWith(".md") ||
      displayName.endsWith(".markdown") ||
      mimeLower == "application/pdf" ||
      mimeLower.contains("markdown")
    ) {
      return false
    }

    // Peek first 4 magic bytes: ZIP (`PK\x03\x04`) vs PDF (`%PDF`)
    val header = ByteArray(4)
    val readCount = runCatching {
      contentResolver.openInputStream(uri)?.use { it.read(header) } ?: 0
    }.getOrDefault(0)
    return readCount >= 4 &&
      header[0] == 0x50.toByte() &&
      header[1] == 0x4B.toByte() &&
      header[2] == 0x03.toByte() &&
      header[3] == 0x04.toByte()
  }
}
