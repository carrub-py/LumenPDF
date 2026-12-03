package com.lumenpdf.reader.pdf

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.Closeable
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TtsUiState(
  val isReady: Boolean = false,
  val isSpeaking: Boolean = false,
  val isPaused: Boolean = false,
  val currentPageIndex: Int = -1,
  val errorMessage: String? = null,
)

/**
 * Offline Text-to-Speech controller for hands-free PDF listening on Redmi Pad.
 * Automatically chunks long pages into clean sentences and notifies when a page finishes
 * so the reader can auto-advance to the next page.
 */
class PdfTtsController(
  context: Context,
  private val onPageCompleted: (Int) -> Unit,
) : Closeable {

  private val _state = MutableStateFlow(TtsUiState())
  val state: StateFlow<TtsUiState> = _state.asStateFlow()

  @Volatile
  private var tts: TextToSpeech? = null
  @Volatile
  private var speechRate: Float = 1.0f
  @Volatile
  private var currentChunks: List<String> = emptyList()
  @Volatile
  private var currentChunkIndex: Int = 0
  @Volatile
  private var activePageIndex: Int = -1

  init {
    tts = TextToSpeech(context.applicationContext) { status ->
      if (status == TextToSpeech.SUCCESS) {
        val engine = tts
        if (engine != null) {
          val preferred = Locale.forLanguageTag("es-AR")
          val fallbackEs = Locale.forLanguageTag("es-ES")
          val res = engine.setLanguage(preferred)
          if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            val resEs = engine.setLanguage(fallbackEs)
            if (resEs == TextToSpeech.LANG_MISSING_DATA || resEs == TextToSpeech.LANG_NOT_SUPPORTED) {
              engine.setLanguage(Locale.getDefault())
            }
          }
          engine.setSpeechRate(speechRate)
          engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
              if (!_state.value.isSpeaking || _state.value.isPaused) return
              val expectedId = "lumen_p${activePageIndex}_c${currentChunkIndex}"
              if (utteranceId != null && utteranceId != expectedId) return
              val nextIdx = currentChunkIndex + 1
              if (nextIdx < currentChunks.size) {
                currentChunkIndex = nextIdx
                speakCurrentChunk()
              } else {
                val finishedPage = activePageIndex
                onPageCompleted(finishedPage)
              }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
              _state.value = _state.value.copy(isSpeaking = false, isPaused = false)
            }
          })
          _state.value = _state.value.copy(isReady = true, errorMessage = null)
        }
      } else {
        _state.value = _state.value.copy(
          isReady = false,
          errorMessage = "Motor de lectura en voz alta no disponible en esta tablet.",
        )
      }
    }
  }

  fun setSpeechRate(rate: Float) {
    speechRate = rate.coerceIn(0.75f, 1.75f)
    tts?.setSpeechRate(speechRate)
  }

  fun speakPage(pageIndex: Int, rawText: String) {
    val engine = tts
    if (engine == null || !_state.value.isReady) return
    val chunks = splitIntoChunks(rawText)
    if (chunks.isEmpty()) {
      _state.value = _state.value.copy(
        isSpeaking = false,
        isPaused = false,
        errorMessage = "Esta página no contiene texto seleccionable (puede ser una imagen escaneada).",
      )
      return
    }
    activePageIndex = pageIndex
    currentChunks = chunks
    currentChunkIndex = 0
    _state.value = _state.value.copy(
      isSpeaking = true,
      isPaused = false,
      currentPageIndex = pageIndex,
      errorMessage = null,
    )
    speakCurrentChunk()
  }

  fun pause() {
    if (!_state.value.isSpeaking) return
    tts?.stop()
    _state.value = _state.value.copy(isPaused = true)
  }

  fun resume() {
    if (!_state.value.isSpeaking || !_state.value.isPaused) return
    _state.value = _state.value.copy(isPaused = false)
    speakCurrentChunk()
  }

  fun stop() {
    tts?.stop()
    currentChunks = emptyList()
    currentChunkIndex = 0
    activePageIndex = -1
    _state.value = _state.value.copy(isSpeaking = false, isPaused = false, currentPageIndex = -1)
  }

  fun clearError() {
    _state.value = _state.value.copy(errorMessage = null)
  }

  private fun speakCurrentChunk() {
    val engine = tts ?: return
    val text = currentChunks.getOrNull(currentChunkIndex) ?: return
    engine.setSpeechRate(speechRate)
    val params = Bundle()
    engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "lumen_p${activePageIndex}_c${currentChunkIndex}")
  }

  override fun close() {
    runCatching { tts?.stop() }
    runCatching { tts?.shutdown() }
    tts = null
  }

  companion object {
    fun splitIntoChunks(rawText: String, maxChunkChars: Int = 360): List<String> {
      val cleaned = rawText.replace(Regex("\\s+"), " ").trim()
      if (cleaned.isEmpty()) return emptyList()
      val sentences = cleaned.split(Regex("(?<=[.!?;:])\\s+"))
      val chunks = mutableListOf<String>()
      val current = StringBuilder()
      for (sentence in sentences) {
        if (sentence.isBlank()) continue
        if (current.length + sentence.length + 1 <= maxChunkChars) {
          if (current.isNotEmpty()) current.append(' ')
          current.append(sentence)
        } else {
          if (current.isNotEmpty()) {
            chunks.add(current.toString())
            current.clear()
          }
          if (sentence.length <= maxChunkChars) {
            current.append(sentence)
          } else {
            var idx = 0
            while (idx < sentence.length) {
              val end = (idx + maxChunkChars).coerceAtMost(sentence.length)
              chunks.add(sentence.substring(idx, end).trim())
              idx = end
            }
          }
        }
      }
      if (current.isNotEmpty()) chunks.add(current.toString())
      return chunks
    }
  }
}
