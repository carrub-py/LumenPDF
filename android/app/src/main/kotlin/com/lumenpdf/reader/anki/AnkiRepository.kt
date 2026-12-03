package com.lumenpdf.reader.anki

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class AnkiRepository(
  context: Context,
  val dbHelper: AnkiDatabaseHelper,
) {
  private val importer = AnkiImporter(context.applicationContext, dbHelper)

  suspend fun importPackageUri(
    uri: Uri,
    onProgress: (AnkiImportProgress) -> Unit = {},
  ): Result<AnkiImportResult> = withContext(Dispatchers.IO) {
    runCatching { importer.importFromUri(uri, onProgress) }
  }

  suspend fun listDecks(): List<AnkiDeckSummary> = withContext(Dispatchers.IO) {
    dbHelper.listDecks()
  }

  suspend fun getStudyStats(): AnkiStudyStats = withContext(Dispatchers.IO) {
    dbHelper.getStudyStats()
  }

  suspend fun getStudyQueue(deckId: String, mode: AnkiStudyMode, limit: Int = 60): AnkiStudyQueue? =
    withContext(Dispatchers.IO) {
      dbHelper.getStudyQueue(deckId, mode, limit)
    }

  suspend fun getQuizChoices(deckId: String, cardId: String, correctLabel: String): List<AnkiQuizChoice> =
    withContext(Dispatchers.IO) {
      dbHelper.getQuizChoices(deckId, cardId, correctLabel)
    }

  suspend fun answerCard(
    cardId: String,
    rating: Int,
    studyMode: AnkiStudyMode,
    durationMs: Long,
  ): AnkiAnswerOutcome? = withContext(Dispatchers.IO) {
    dbHelper.answerCard(cardId, rating, studyMode, durationMs)
  }

  suspend fun undoReview(cardId: String, reviewId: Long, prev: AnkiCardSnapshot): Boolean =
    withContext(Dispatchers.IO) {
      dbHelper.undoReview(cardId, reviewId, prev)
    }

  suspend fun toggleFlag(cardId: String): Boolean = withContext(Dispatchers.IO) {
    dbHelper.toggleFlag(cardId)
  }

  suspend fun toggleSuspend(cardId: String): Boolean = withContext(Dispatchers.IO) {
    dbHelper.toggleSuspend(cardId)
  }

  suspend fun deleteCard(cardId: String): Boolean = withContext(Dispatchers.IO) {
    dbHelper.deleteCard(cardId)
  }

  suspend fun resetDeckProgress(deckId: String): Int = withContext(Dispatchers.IO) {
    dbHelper.resetDeckProgress(deckId)
  }

  suspend fun deleteDeck(deckId: String): Boolean = withContext(Dispatchers.IO) {
    dbHelper.deleteDeck(deckId)
  }

  suspend fun createManualCard(
    deckName: String,
    front: String,
    back: String,
    tags: List<String> = emptyList(),
    isCloze: Boolean = false,
  ): AnkiCard = withContext(Dispatchers.IO) {
    dbHelper.createManualCard(deckName, front, back, tags, isCloze)
  }

  suspend fun browseCards(
    deckId: String?,
    query: String,
    status: AnkiBrowseStatus,
    offset: Int = 0,
    limit: Int = 40,
  ): AnkiBrowseResult = withContext(Dispatchers.IO) {
    dbHelper.browseCards(deckId, query, status, offset, limit)
  }

  fun resolveMediaFromUrl(urlString: String): Pair<File, String>? {
    val parsed = runCatching { Uri.parse(urlString) }.getOrNull() ?: return null
    if (parsed.host != AnkiTemplateEngine.MEDIA_HOST) return null
    // Note: android.net.Uri.pathSegments already decodes %XX once! Do NOT double-decode with URLDecoder
    // or literal '+' (e.g. "C++.png") and '%20' filenames would be corrupted.
    val segs = parsed.pathSegments
    if (segs.size < 3 || segs[0] != "media") return null
    val importId = segs[1]
    val filename = segs.drop(2).joinToString("/")
    val file = dbHelper.resolveMediaFile(importId, filename) ?: return null
    return file to guessMimeType(filename)
  }

  companion object {
    fun guessMimeType(filename: String): String {
      return when (filename.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "bmp" -> "image/bmp"
        "avif" -> "image/avif"
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/wav"
        "m4a", "aac" -> "audio/mp4"
        "flac" -> "audio/flac"
        "opus" -> "audio/opus"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "css" -> "text/css"
        else -> "application/octet-stream"
      }
    }
  }
}
