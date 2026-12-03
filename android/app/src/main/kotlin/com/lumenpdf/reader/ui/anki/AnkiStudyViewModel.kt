package com.lumenpdf.reader.ui.anki

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.anki.AnkiCard
import com.lumenpdf.reader.anki.AnkiCardSnapshot
import com.lumenpdf.reader.anki.AnkiDeckSummary
import com.lumenpdf.reader.anki.AnkiIntervalPreview
import com.lumenpdf.reader.anki.AnkiQuizChoice
import com.lumenpdf.reader.anki.AnkiRepository
import com.lumenpdf.reader.anki.AnkiScheduler
import com.lumenpdf.reader.anki.AnkiStudyMode
import com.lumenpdf.reader.anki.AnkiStudyTheme
import com.lumenpdf.reader.anki.AnkiTemplateEngine
import com.lumenpdf.reader.anki.RenderedAnkiCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudyUndoEntry(
  val card: AnkiCard,
  val reviewId: Long,
  val previousSnapshot: AnkiCardSnapshot,
  val wasCorrect: Boolean,
)

data class AnkiStudyUiState(
  val deck: AnkiDeckSummary? = null,
  val mode: AnkiStudyMode = AnkiStudyMode.SRS,
  val theme: AnkiStudyTheme = AnkiStudyTheme.DARK,
  val queue: List<AnkiCard> = emptyList(),
  val totalInMode: Int = 0,
  val isLoading: Boolean = true,
  val revealed: Boolean = false,
  val rendered: RenderedAnkiCard? = null,
  val intervals: AnkiIntervalPreview? = null,
  val typedInput: String = "",
  val quizChoices: List<AnkiQuizChoice> = emptyList(),
  val selectedQuizIdx: Int? = null,
  val showScratchpad: Boolean = false,
  val playbackRate: Float = 1.0f,
  val autoPlayAudio: Boolean = true,
  val reviewedCount: Int = 0,
  val correctCount: Int = 0,
  val comboStreak: Int = 0,
  val bestCombo: Int = 0,
  val canUndo: Boolean = false,
  val zoomImageUrl: String? = null,
) {
  val currentCard: AnkiCard? get() = queue.firstOrNull()
}

class AnkiStudyViewModel(
  private val deckId: String,
  initialMode: AnkiStudyMode,
  val repository: AnkiRepository,
) : ViewModel() {

  private val _uiState = MutableStateFlow(AnkiStudyUiState(mode = initialMode))
  val uiState: StateFlow<AnkiStudyUiState> = _uiState.asStateFlow()

  private val undoStack = ArrayDeque<StudyUndoEntry>()
  private var cardStartedMs = System.currentTimeMillis()
  private var isAnswering = false

  init {
    loadQueue(initialMode)
  }

  fun setMode(mode: AnkiStudyMode) {
    if (_uiState.value.mode == mode && !_uiState.value.isLoading && _uiState.value.queue.isNotEmpty()) return
    loadQueue(mode)
  }

  fun setTheme(theme: AnkiStudyTheme) {
    _uiState.update { it.copy(theme = theme) }
  }

  fun setTypedInput(value: String) {
    _uiState.update { it.copy(typedInput = value) }
  }

  fun toggleScratchpad() {
    _uiState.update { it.copy(showScratchpad = !it.showScratchpad) }
  }

  fun setPlaybackRate(rate: Float) {
    _uiState.update { it.copy(playbackRate = rate) }
  }

  fun toggleAutoPlayAudio() {
    _uiState.update { it.copy(autoPlayAudio = !it.autoPlayAudio) }
  }

  fun setZoomImageUrl(url: String?) {
    _uiState.update { it.copy(zoomImageUrl = url) }
  }

  fun revealAnswer() {
    _uiState.update { it.copy(revealed = true) }
  }

  fun selectQuizChoice(index: Int) {
    val st = _uiState.value
    if (st.selectedQuizIdx != null || index !in st.quizChoices.indices) return
    _uiState.update { it.copy(selectedQuizIdx = index, revealed = true) }
  }

  fun loadQueue(targetMode: AnkiStudyMode) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          mode = targetMode,
          isLoading = true,
          revealed = false,
          typedInput = "",
          selectedQuizIdx = null,
        )
      }
      val q = repository.getStudyQueue(deckId, targetMode, 60)
      val first = q?.cards?.firstOrNull()
      val rendered = first?.let { AnkiTemplateEngine.renderCard(it) }
      val ivls = first?.let { AnkiScheduler.previewIntervals(it) }
      val choices = if (targetMode == AnkiStudyMode.QUIZ && first != null && rendered != null) {
        repository.getQuizChoices(deckId, first.id, rendered.plainBackPreview)
      } else emptyList()

      cardStartedMs = System.currentTimeMillis()
      _uiState.update {
        it.copy(
          deck = q?.deck,
          mode = targetMode,
          queue = q?.cards.orEmpty(),
          totalInMode = q?.totalInMode ?: 0,
          isLoading = false,
          revealed = false,
          rendered = rendered,
          intervals = ivls,
          quizChoices = choices,
          selectedQuizIdx = null,
          typedInput = "",
        )
      }
    }
  }

  fun answerCurrent(rating: Int) {
    if (isAnswering) return
    val st = _uiState.value
    val card = st.currentCard ?: return
    val durationMs = (System.currentTimeMillis() - cardStartedMs).coerceAtLeast(200L)
    isAnswering = true

    viewModelScope.launch {
      try {
        val outcome = repository.answerCard(card.id, rating, st.mode, durationMs) ?: return@launch
      val isCorrect = rating >= 2
      if (undoStack.size >= 20) undoStack.removeFirst()
      undoStack.addLast(
        StudyUndoEntry(
          card = card,
          reviewId = outcome.reviewId,
          previousSnapshot = outcome.previousSnapshot,
          wasCorrect = isCorrect,
        ),
      )

      val rest = st.queue.drop(1).toMutableList()
      if (st.mode == AnkiStudyMode.SRS && rating == 1) {
        val insertAt = minOf(3, rest.size)
        rest.add(insertAt, outcome.card)
      }

      val nextCard = rest.firstOrNull()
      val nextRendered = nextCard?.let { AnkiTemplateEngine.renderCard(it) }
      val nextIvls = nextCard?.let { AnkiScheduler.previewIntervals(it) }
      val nextChoices = if (st.mode == AnkiStudyMode.QUIZ && nextCard != null && nextRendered != null) {
        repository.getQuizChoices(deckId, nextCard.id, nextRendered.plainBackPreview)
      } else emptyList()

      val nextCombo = if (isCorrect) st.comboStreak + 1 else 0
      cardStartedMs = System.currentTimeMillis()

      _uiState.update {
        it.copy(
          queue = rest,
          revealed = false,
          rendered = nextRendered,
          intervals = nextIvls,
          typedInput = "",
          quizChoices = nextChoices,
          selectedQuizIdx = null,
          reviewedCount = it.reviewedCount + 1,
          correctCount = if (isCorrect) it.correctCount + 1 else it.correctCount,
          comboStreak = nextCombo,
          bestCombo = maxOf(it.bestCombo, nextCombo),
          canUndo = undoStack.isNotEmpty(),
        )
      }
      } finally {
        isAnswering = false
      }
    }
  }

  fun undoLast() {
    val last = undoStack.removeLastOrNull() ?: return
    viewModelScope.launch {
      repository.undoReview(last.card.id, last.reviewId, last.previousSnapshot)
      val currentQueue = _uiState.value.queue
      val restoredQueue = listOf(last.card) + currentQueue.filter { it.id != last.card.id }
      val rendered = AnkiTemplateEngine.renderCard(last.card)
      val ivls = AnkiScheduler.previewIntervals(last.card)
      val choices = if (_uiState.value.mode == AnkiStudyMode.QUIZ) {
        repository.getQuizChoices(deckId, last.card.id, rendered.plainBackPreview)
      } else emptyList()

      cardStartedMs = System.currentTimeMillis()
      _uiState.update {
        it.copy(
          queue = restoredQueue,
          revealed = false,
          rendered = rendered,
          intervals = ivls,
          typedInput = "",
          quizChoices = choices,
          selectedQuizIdx = null,
          reviewedCount = (it.reviewedCount - 1).coerceAtLeast(0),
          correctCount = if (last.wasCorrect) (it.correctCount - 1).coerceAtLeast(0) else it.correctCount,
          canUndo = undoStack.isNotEmpty(),
        )
      }
    }
  }

  fun toggleFlagCurrent() {
    val card = _uiState.value.currentCard ?: return
    viewModelScope.launch {
      val next = repository.toggleFlag(card.id)
      _uiState.update { st ->
        val updated = st.queue.mapIndexed { idx, c -> if (idx == 0) c.copy(flagged = next) else c }
        st.copy(queue = updated)
      }
    }
  }

  fun suspendCurrent() {
    val card = _uiState.value.currentCard ?: return
    viewModelScope.launch {
      repository.toggleSuspend(card.id)
      val rest = _uiState.value.queue.drop(1)
      val nextCard = rest.firstOrNull()
      val nextRendered = nextCard?.let { AnkiTemplateEngine.renderCard(it) }
      val nextIvls = nextCard?.let { AnkiScheduler.previewIntervals(it) }
      cardStartedMs = System.currentTimeMillis()
      _uiState.update {
        it.copy(
          queue = rest,
          revealed = false,
          rendered = nextRendered,
          intervals = nextIvls,
          typedInput = "",
          selectedQuizIdx = null,
        )
      }
    }
  }

  companion object {
    fun factory(
      deckId: String,
      initialMode: AnkiStudyMode,
      repository: AnkiRepository,
    ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T =
        AnkiStudyViewModel(deckId, initialMode, repository) as T
    }
  }
}
