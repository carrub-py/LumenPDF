package com.lumenpdf.reader.anki

enum class AnkiCardState {
  NEW,
  LEARNING,
  REVIEW,
  RELEARNING,
}

enum class AnkiStudyMode(val label: String) {
  SRS("Repaso SRS"),
  QUIZ("Quiz 4 opciones"),
  CRAM("Repaso libre"),
  FLAGGED("Marcadas"),
}

enum class AnkiStudyTheme(val label: String) {
  DARK("Oscuro"),
  LIGHT("Claro"),
  SEPIA("Sepia"),
  OLED("OLED"),
}

data class AnkiDeckSummary(
  val id: String,
  val importId: String,
  val name: String,
  val shortName: String,
  val parentName: String?,
  val description: String,
  val totalCards: Int,
  val newCount: Int,
  val learningCount: Int,
  val reviewDueCount: Int,
  val matureCount: Int,
  val flaggedCount: Int,
  val suspendedCount: Int,
  val masteryPercent: Int,
  val importedAt: Long,
  val lastStudiedAt: Long,
  val sourceFileName: String,
  val mediaCount: Int,
)

data class AnkiCard(
  val id: String,
  val deckId: String,
  val importId: String,
  val noteId: String,
  val ord: Int,
  val deckName: String,
  val modelName: String,
  val templateName: String,
  val isCloze: Boolean,
  val css: String,
  val qfmt: String,
  val afmt: String,
  val fields: Map<String, String>,
  val fieldOrder: List<String>,
  val tags: List<String>,
  val state: AnkiCardState,
  val dueAt: Long,
  val intervalDays: Double,
  val easeFactor: Double,
  val reps: Int,
  val lapses: Int,
  val flagged: Boolean,
  val suspended: Boolean,
)

data class AnkiIntervalPreview(
  val again: String,
  val hard: String,
  val good: String,
  val easy: String,
)

data class AnkiQuizChoice(
  val cardId: String,
  val label: String,
  val isCorrect: Boolean,
)

data class AnkiCardSnapshot(
  val state: AnkiCardState,
  val dueAt: Long,
  val intervalDays: Double,
  val easeFactor: Double,
  val reps: Int,
  val lapses: Int,
)

data class AnkiAnswerOutcome(
  val card: AnkiCard,
  val reviewId: Long,
  val previousSnapshot: AnkiCardSnapshot,
)

data class AnkiStudyQueue(
  val deck: AnkiDeckSummary,
  val mode: AnkiStudyMode,
  val cards: List<AnkiCard>,
  val totalInMode: Int,
)

data class AnkiHeatmapDay(
  val dayKey: String,
  val count: Int,
  val correct: Int,
)

data class AnkiStudyStats(
  val totalDecks: Int,
  val totalCards: Int,
  val dueToday: Int,
  val studiedToday: Int,
  val correctToday: Int,
  val accuracyPercent: Int,
  val streakDays: Int,
  val matureCards: Int,
  val learningCards: Int,
  val newCards: Int,
  val heatmap: List<AnkiHeatmapDay>,
)

enum class AnkiImportStage {
  SCANNING,
  EXTRACTING,
  PARSING,
  INDEXING,
  DONE,
  ERROR,
}

data class AnkiImportProgress(
  val stage: AnkiImportStage,
  val fileName: String,
  val percent: Int,
  val message: String,
  val processedEntries: Int = 0,
  val importedCards: Int = 0,
  val importedMedia: Int = 0,
  val deckCount: Int = 0,
)

data class AnkiImportResult(
  val importId: String,
  val sourceFileName: String,
  val deckCount: Int,
  val importedCards: Int,
  val importedMedia: Int,
  val formatVersion: String,
)

enum class AnkiBrowseStatus(val label: String) {
  ALL("Todas"),
  DUE("Pendientes"),
  NEW("Nuevas"),
  MATURE("Maduras"),
  FLAGGED("Marcadas"),
  SUSPENDED("Suspendidas"),
}

data class AnkiBrowseResult(
  val total: Int,
  val offset: Int,
  val limit: Int,
  val cards: List<AnkiCard>,
)
