package com.lumenpdf.reader.ui.anki

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.anki.AnkiBrowseResult
import com.lumenpdf.reader.anki.AnkiBrowseStatus
import com.lumenpdf.reader.anki.AnkiDeckSummary
import com.lumenpdf.reader.anki.AnkiImportProgress
import com.lumenpdf.reader.anki.AnkiImportStage
import com.lumenpdf.reader.anki.AnkiRepository
import com.lumenpdf.reader.anki.AnkiStudyStats
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AnkiHubUiState(
  val decks: List<AnkiDeckSummary> = emptyList(),
  val stats: AnkiStudyStats? = null,
  val searchQuery: String = "",
  val isLoading: Boolean = true,
  val importProgress: AnkiImportProgress? = null,
  val isImporting: Boolean = false,
  val browseDeckId: String? = null,
  val browseQuery: String = "",
  val browseStatus: AnkiBrowseStatus = AnkiBrowseStatus.ALL,
  val browseResult: AnkiBrowseResult? = null,
  val browseLoading: Boolean = false,
  val snackbarMessage: String? = null,
)

class AnkiHubViewModel(
  private val repository: AnkiRepository,
) : ViewModel() {

  private val _uiState = MutableStateFlow(AnkiHubUiState())
  val uiState: StateFlow<AnkiHubUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      val decks = repository.listDecks()
      val stats = repository.getStudyStats()
      _uiState.update {
        it.copy(decks = decks, stats = stats, isLoading = false)
      }
    }
  }

  fun updateSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun clearSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun importPackages(uris: List<Uri>) {
    if (uris.isEmpty() || _uiState.value.isImporting) return
    viewModelScope.launch {
      _uiState.update { it.copy(isImporting = true) }
      var lastMsg: String? = null
      for (uri in uris) {
        val result = repository.importPackageUri(uri) { prog ->
          _uiState.update { it.copy(importProgress = prog) }
        }
        result.onSuccess { res ->
          lastMsg = "Importado: ${res.importedCards} tarjetas en ${res.deckCount} mazo(s) (${res.importedMedia} multimedia)."
          refresh()
        }.onFailure { err ->
          lastMsg = "Error al importar: ${err.message ?: "archivo inválido"}"
        }
      }
      _uiState.update {
        it.copy(isImporting = false, snackbarMessage = lastMsg)
      }
      delay(2800L)
      _uiState.update { state ->
        if (!state.isImporting && (state.importProgress?.stage == AnkiImportStage.DONE || state.importProgress?.stage == AnkiImportStage.ERROR)) {
          state.copy(importProgress = null)
        } else state
      }
    }
  }

  fun createManualCard(
    deckName: String,
    front: String,
    back: String,
    tagsRaw: String,
    isCloze: Boolean,
  ) {
    if (front.isBlank()) return
    viewModelScope.launch {
      val tags = tagsRaw.split(Regex("""[\s,]+""")).map { it.trim() }.filter { it.isNotEmpty() }
      val target = deckName.trim().ifEmpty { _uiState.value.decks.firstOrNull()?.name ?: "Mis Flashcards Lumen" }
      repository.createManualCard(target, front.trim(), back.trim(), tags, isCloze)
      refresh()
      _uiState.update { it.copy(snackbarMessage = "Tarjeta guardada en \"$target\".") }
    }
  }

  fun resetDeck(deck: AnkiDeckSummary) {
    viewModelScope.launch {
      val count = repository.resetDeckProgress(deck.id)
      refresh()
      _uiState.update { it.copy(snackbarMessage = "Se reiniciaron $count tarjetas en \"${deck.shortName}\".") }
    }
  }

  fun deleteDeck(deck: AnkiDeckSummary) {
    viewModelScope.launch {
      repository.deleteDeck(deck.id)
      refresh()
      _uiState.update { it.copy(snackbarMessage = "Mazo \"${deck.shortName}\" eliminado.") }
    }
  }

  fun openBrowser(deckId: String?) {
    _uiState.update {
      it.copy(
        browseDeckId = deckId,
        browseQuery = "",
        browseStatus = AnkiBrowseStatus.ALL,
      )
    }
    loadBrowsePage(deckId = deckId, query = "", status = AnkiBrowseStatus.ALL, offset = 0)
  }

  fun loadBrowsePage(
    deckId: String? = _uiState.value.browseDeckId,
    query: String = _uiState.value.browseQuery,
    status: AnkiBrowseStatus = _uiState.value.browseStatus,
    offset: Int = _uiState.value.browseResult?.offset ?: 0,
  ) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          browseDeckId = deckId,
          browseQuery = query,
          browseStatus = status,
          browseLoading = true,
        )
      }
      val res = repository.browseCards(deckId, query, status, offset = offset, limit = 30)
      _uiState.update { it.copy(browseResult = res, browseLoading = false) }
    }
  }

  fun toggleBrowseCardFlag(cardId: String) {
    viewModelScope.launch {
      repository.toggleFlag(cardId)
      loadBrowsePage()
      refresh()
    }
  }

  fun toggleBrowseCardSuspend(cardId: String) {
    viewModelScope.launch {
      repository.toggleSuspend(cardId)
      loadBrowsePage()
      refresh()
    }
  }

  fun deleteBrowseCard(cardId: String) {
    viewModelScope.launch {
      repository.deleteCard(cardId)
      loadBrowsePage()
      refresh()
    }
  }

  companion object {
    fun factory(repository: AnkiRepository): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
          AnkiHubViewModel(repository) as T
      }
  }
}
