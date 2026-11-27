package com.lumenpdf.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val pendingOpenDocId = MutableStateFlow<String?>(null)

  /**
   * Optional handler registered while the PDF reader is active with volume-key page turning enabled.
   * Receives +1 for Volume Down (next page) and -1 for Volume Up (previous page).
   * Returns true if the event was consumed.
   */
  var volumeKeyPageTurnHandler: ((Int) -> Boolean)? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    handleIncomingPdfIntent(intent)

    val app = application as LumenPdfApp

    setContent {
      val prefs by app.preferencesStore.state.collectAsStateWithLifecycle()
      val openDocId by pendingOpenDocId.collectAsStateWithLifecycle()
      val useDark = prefs.appDarkMode ?: isSystemInDarkTheme()

      LumenPDFTheme(darkTheme = useDark) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          LumenNavigation(
            pendingOpenDocId = openDocId,
            onConsumedPendingOpen = { pendingOpenDocId.value = null },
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
        if (handler(direction)) return true
      } else if (event.action == KeyEvent.ACTION_UP) {
        // Consume matching UP event so system volume HUD doesn't pop up
        return true
      }
    }
    return super.dispatchKeyEvent(event)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingPdfIntent(intent)
  }

  private fun handleIncomingPdfIntent(intent: Intent?) {
    if (intent?.action != Intent.ACTION_VIEW) return
    val uri: Uri = intent.data ?: return
    val app = application as LumenPdfApp
    lifecycleScope.launch {
      app.repository.importPdfUri(uri = uri, forceLocalCopy = true)
        .onSuccess { doc ->
          pendingOpenDocId.value = doc.id
        }
    }
  }
}
