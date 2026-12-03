package com.lumenpdf.reader.anki

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class AnkiDatabaseHelper(context: Context) : SQLiteOpenHelper(
  context.applicationContext,
  DB_NAME,
  null,
  DB_VERSION,
) {
  private val appContext = context.applicationContext

  val mediaRootDir: File
    get() = File(appContext.filesDir, "anki_media").apply { mkdirs() }

  init {
    setWriteAheadLoggingEnabled(true)
  }

  override fun onConfigure(db: SQLiteDatabase) {
    super.onConfigure(db)
    db.setForeignKeyConstraintsEnabled(true)
  }

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE anki_imports (
        id TEXT PRIMARY KEY NOT NULL,
        source_file_name TEXT NOT NULL,
        format_version TEXT NOT NULL,
        media_count INTEGER NOT NULL DEFAULT 0,
        imported_at INTEGER NOT NULL
      )
      """.trimIndent(),
    )

    db.execSQL(
      """
      CREATE TABLE anki_decks (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        anki_deck_id TEXT NOT NULL,
        name TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        imported_at INTEGER NOT NULL,
        last_studied_at INTEGER NOT NULL DEFAULT 0
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_anki_decks_import ON anki_decks(import_id)")
    db.execSQL("CREATE INDEX idx_anki_decks_name ON anki_decks(name)")

    db.execSQL(
      """
      CREATE TABLE anki_notetypes (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        anki_model_id TEXT NOT NULL,
        name TEXT NOT NULL,
        is_cloze INTEGER NOT NULL DEFAULT 0,
        css TEXT NOT NULL DEFAULT '',
        field_names_json TEXT NOT NULL,
        templates_json TEXT NOT NULL
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_anki_notetypes_import ON anki_notetypes(import_id)")

    db.execSQL(
      """
      CREATE TABLE anki_cards (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        deck_id TEXT NOT NULL REFERENCES anki_decks(id) ON DELETE CASCADE,
        notetype_id TEXT NOT NULL REFERENCES anki_notetypes(id) ON DELETE CASCADE,
        note_id TEXT NOT NULL,
        ord INTEGER NOT NULL DEFAULT 0,
        fields_json TEXT NOT NULL,
        tags_text TEXT NOT NULL DEFAULT '',
        search_text TEXT NOT NULL DEFAULT '',
        answer_snippet TEXT NOT NULL DEFAULT '',
        state TEXT NOT NULL DEFAULT 'NEW',
        due_at INTEGER NOT NULL DEFAULT 0,
        interval_days REAL NOT NULL DEFAULT 0,
        ease_factor REAL NOT NULL DEFAULT 2.5,
        reps INTEGER NOT NULL DEFAULT 0,
        lapses INTEGER NOT NULL DEFAULT 0,
        flagged INTEGER NOT NULL DEFAULT 0,
        suspended INTEGER NOT NULL DEFAULT 0,
        created_at INTEGER NOT NULL DEFAULT 0
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_anki_cards_deck_state_due ON anki_cards(deck_id, suspended, state, due_at)")
    db.execSQL("CREATE INDEX idx_anki_cards_deck_flagged ON anki_cards(deck_id, flagged)")
    db.execSQL("CREATE INDEX idx_anki_cards_import ON anki_cards(import_id)")

    db.execSQL(
      """
      CREATE TABLE anki_media (
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        filename TEXT NOT NULL,
        filename_lower TEXT NOT NULL,
        disk_file TEXT NOT NULL,
        PRIMARY KEY (import_id, filename_lower)
      )
      """.trimIndent(),
    )

    db.execSQL(
      """
      CREATE TABLE anki_reviews (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        card_id TEXT NOT NULL,
        deck_id TEXT NOT NULL,
        rating INTEGER NOT NULL,
        study_mode TEXT NOT NULL,
        duration_ms INTEGER NOT NULL DEFAULT 0,
        reviewed_at INTEGER NOT NULL,
        day_key TEXT NOT NULL
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_anki_reviews_day ON anki_reviews(day_key)")
    db.execSQL("CREATE INDEX idx_anki_reviews_deck ON anki_reviews(deck_id)")
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    // Future migrations
  }

  private fun formatDayKey(epochMs: Long): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    return sdf.format(Date(epochMs))
  }

  private fun splitDeckPath(fullName: String): Pair<String, String?> {
    val clean = fullName.replace("\u001F", "::").trim().ifEmpty { "Mazo sin nombre" }
    val parts = clean.split("::").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size <= 1) return clean to null
    return parts.last() to parts.dropLast(1).joinToString(" :: ")
  }

  fun listDecks(nowMs: Long = System.currentTimeMillis()): List<AnkiDeckSummary> {
    val db = readableDatabase
    val learnCutoff = (nowMs + 15 * AnkiScheduler.MINUTE_MS).toString()
    val sql = """
      SELECT
        d.id,
        d.import_id,
        d.name,
        d.description,
        d.imported_at,
        d.last_studied_at,
        i.source_file_name,
        i.media_count,
        COUNT(c.id) AS total_cards,
        SUM(CASE WHEN c.suspended = 0 AND c.state = 'NEW' THEN 1 ELSE 0 END) AS new_count,
        SUM(CASE WHEN c.suspended = 0 AND c.state IN ('LEARNING', 'RELEARNING') AND c.due_at <= ? THEN 1 ELSE 0 END) AS learning_count,
        SUM(CASE WHEN c.suspended = 0 AND c.state = 'REVIEW' AND c.due_at <= ? THEN 1 ELSE 0 END) AS review_due_count,
        SUM(CASE WHEN c.suspended = 0 AND c.state = 'REVIEW' AND c.interval_days >= 21 THEN 1 ELSE 0 END) AS mature_count,
        SUM(CASE WHEN c.flagged = 1 THEN 1 ELSE 0 END) AS flagged_count,
        SUM(CASE WHEN c.suspended = 1 THEN 1 ELSE 0 END) AS suspended_count
      FROM anki_decks d
      JOIN anki_imports i ON i.id = d.import_id
      LEFT JOIN anki_cards c ON c.deck_id = d.id
      GROUP BY d.id
      ORDER BY d.last_studied_at DESC, d.name COLLATE NOCASE ASC
    """.trimIndent()

    val out = mutableListOf<AnkiDeckSummary>()
    db.rawQuery(sql, arrayOf(learnCutoff, nowMs.toString())).use { cur ->
      while (cur.moveToNext()) {
        val name = cur.getString(2).orEmpty().ifEmpty { "Mazo" }
        val (shortName, parentName) = splitDeckPath(name)
        val total = cur.getInt(8)
        val newCnt = cur.getInt(9)
        val learnCnt = cur.getInt(10)
        val dueCnt = cur.getInt(11)
        val matureCnt = cur.getInt(12)
        val flaggedCnt = cur.getInt(13)
        val suspCnt = cur.getInt(14)
        val activeTotal = max(0, total - suspCnt)
        val studied = max(0, activeTotal - newCnt)
        val mastery = if (activeTotal == 0) 0 else min(100, (((matureCnt + studied * 0.35) / activeTotal) * 100.0).roundToInt())

        out.add(
          AnkiDeckSummary(
            id = cur.getString(0),
            importId = cur.getString(1),
            name = name,
            shortName = shortName,
            parentName = parentName,
            description = cur.getString(3).orEmpty(),
            importedAt = cur.getLong(4),
            lastStudiedAt = cur.getLong(5),
            sourceFileName = cur.getString(6).orEmpty(),
            mediaCount = cur.getInt(7),
            totalCards = total,
            newCount = newCnt,
            learningCount = learnCnt,
            reviewDueCount = dueCnt,
            matureCount = matureCnt,
            flaggedCount = flaggedCnt,
            suspendedCount = suspCnt,
            masteryPercent = mastery,
          ),
        )
      }
    }
    return out
  }

  private fun getDeckAndSubdeckIds(deckId: String): Pair<AnkiDeckSummary, List<String>>? {
    val all = listDecks()
    val root = all.firstOrNull { it.id == deckId } ?: return null
    val prefix = "${root.name}::"
    val ids = all
      .filter { it.id == root.id || (it.importId == root.importId && it.name.startsWith(prefix)) }
      .map { it.id }
    return root to ids
  }

  private fun cursorToCard(c: Cursor): AnkiCard {
    val fieldsMap = LinkedHashMap<String, String>()
    runCatching {
      val obj = JSONObject(c.getString(c.getColumnIndexOrThrow("fields_json")))
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        fieldsMap[k] = obj.optString(k, "")
      }
    }

    val fieldOrder = mutableListOf<String>()
    runCatching {
      val arr = JSONArray(c.getString(c.getColumnIndexOrThrow("field_names_json")))
      for (i in 0 until arr.length()) fieldOrder.add(arr.optString(i, "Field${i + 1}"))
    }
    if (fieldOrder.isEmpty()) fieldOrder.addAll(fieldsMap.keys)

    val ord = c.getInt(c.getColumnIndexOrThrow("ord"))
    val isCloze = c.getInt(c.getColumnIndexOrThrow("is_cloze")) == 1
    var tplName = "Card ${ord + 1}"
    var qfmt = ""
    var afmt = ""
    runCatching {
      val arr = JSONArray(c.getString(c.getColumnIndexOrThrow("templates_json")))
      var chosen: JSONObject? = null
      if (isCloze && arr.length() > 0) {
        chosen = arr.optJSONObject(0)
      } else {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          if (obj.optInt("ord", i) == ord) {
            chosen = obj
            break
          }
        }
        if (chosen == null && arr.length() > 0) {
          chosen = arr.optJSONObject(ord.coerceIn(0, arr.length() - 1))
        }
      }
      if (chosen != null) {
        tplName = chosen.optString("name", tplName)
        qfmt = chosen.optString("qfmt", "")
        afmt = chosen.optString("afmt", "")
      }
    }
    if (qfmt.isEmpty()) qfmt = "{{${fieldOrder.getOrNull(0) ?: "Front"}}}"
    if (afmt.isEmpty()) afmt = "{{FrontSide}}<hr id=answer>{{${fieldOrder.getOrNull(1) ?: fieldOrder.getOrNull(0) ?: "Back"}}}"

    val tags = c.getString(c.getColumnIndexOrThrow("tags_text"))
      .orEmpty()
      .split(Regex("""\s+"""))
      .map { it.trim() }
      .filter { it.isNotEmpty() }

    val stateStr = c.getString(c.getColumnIndexOrThrow("state")).orEmpty()
    val state = runCatching { AnkiCardState.valueOf(stateStr) }.getOrDefault(AnkiCardState.NEW)

    return AnkiCard(
      id = c.getString(c.getColumnIndexOrThrow("id")),
      deckId = c.getString(c.getColumnIndexOrThrow("deck_id")),
      importId = c.getString(c.getColumnIndexOrThrow("import_id")),
      noteId = c.getString(c.getColumnIndexOrThrow("note_id")).orEmpty(),
      ord = ord,
      deckName = c.getString(c.getColumnIndexOrThrow("deck_name")).orEmpty(),
      modelName = c.getString(c.getColumnIndexOrThrow("model_name")).orEmpty().ifEmpty { "Basic" },
      templateName = tplName,
      isCloze = isCloze,
      css = c.getString(c.getColumnIndexOrThrow("css")).orEmpty(),
      qfmt = qfmt,
      afmt = afmt,
      fields = fieldsMap,
      fieldOrder = fieldOrder,
      tags = tags,
      state = state,
      dueAt = c.getLong(c.getColumnIndexOrThrow("due_at")),
      intervalDays = c.getDouble(c.getColumnIndexOrThrow("interval_days")),
      easeFactor = c.getDouble(c.getColumnIndexOrThrow("ease_factor")),
      reps = c.getInt(c.getColumnIndexOrThrow("reps")),
      lapses = c.getInt(c.getColumnIndexOrThrow("lapses")),
      flagged = c.getInt(c.getColumnIndexOrThrow("flagged")) == 1,
      suspended = c.getInt(c.getColumnIndexOrThrow("suspended")) == 1,
    )
  }

  private val baseCardSelect = """
    SELECT
      c.*,
      d.name AS deck_name,
      n.name AS model_name,
      n.is_cloze,
      n.css,
      n.field_names_json,
      n.templates_json
    FROM anki_cards c
    JOIN anki_decks d ON d.id = c.deck_id
    JOIN anki_notetypes n ON n.id = c.notetype_id
  """.trimIndent()

  fun getStudyQueue(
    deckId: String,
    mode: AnkiStudyMode,
    limit: Int = 60,
    nowMs: Long = System.currentTimeMillis(),
  ): AnkiStudyQueue? {
    val (root, ids) = getDeckAndSubdeckIds(deckId) ?: return null
    val placeholders = ids.joinToString(",") { "?" }
    val db = readableDatabase
    val cards = mutableListOf<AnkiCard>()
    var totalInMode = 0

    when (mode) {
      AnkiStudyMode.SRS -> {
        val learnCutoff = (nowMs + 15 * AnkiScheduler.MINUTE_MS).toString()
        val dueSql = """
          $baseCardSelect
          WHERE c.deck_id IN ($placeholders)
            AND c.suspended = 0
            AND (
              (c.state IN ('LEARNING', 'RELEARNING') AND c.due_at <= ?)
              OR (c.state = 'REVIEW' AND c.due_at <= ?)
            )
          ORDER BY CASE WHEN c.state IN ('LEARNING', 'RELEARNING') THEN 0 ELSE 1 END, c.due_at ASC
          LIMIT ?
        """.trimIndent()
        db.rawQuery(dueSql, (ids + listOf(learnCutoff, nowMs.toString(), limit.toString())).toTypedArray()).use { cur ->
          while (cur.moveToNext()) cards.add(cursorToCard(cur))
        }

        val newLimit = min(max(0, limit - cards.size), 25)
        if (newLimit > 0) {
          val newSql = """
            $baseCardSelect
            WHERE c.deck_id IN ($placeholders)
              AND c.suspended = 0
              AND c.state = 'NEW'
            ORDER BY c.created_at ASC, c.id ASC
            LIMIT ?
          """.trimIndent()
          db.rawQuery(newSql, (ids + newLimit.toString()).toTypedArray()).use { cur ->
            while (cur.moveToNext()) cards.add(cursorToCard(cur))
          }
        }

        val cntSql = """
          SELECT COUNT(*) FROM anki_cards
          WHERE deck_id IN ($placeholders)
            AND suspended = 0
            AND (
              state = 'NEW'
              OR (state IN ('LEARNING', 'RELEARNING') AND due_at <= ?)
              OR (state = 'REVIEW' AND due_at <= ?)
            )
        """.trimIndent()
        db.rawQuery(cntSql, (ids + listOf(learnCutoff, nowMs.toString())).toTypedArray()).use { cur ->
          if (cur.moveToFirst()) totalInMode = cur.getInt(0)
        }
      }

      AnkiStudyMode.FLAGGED -> {
        val sql = """
          $baseCardSelect
          WHERE c.deck_id IN ($placeholders)
            AND c.suspended = 0
            AND (c.flagged = 1 OR c.lapses >= 2)
          ORDER BY c.flagged DESC, c.lapses DESC, c.due_at ASC
          LIMIT ?
        """.trimIndent()
        db.rawQuery(sql, (ids + limit.toString()).toTypedArray()).use { cur ->
          while (cur.moveToNext()) cards.add(cursorToCard(cur))
        }
        db.rawQuery(
          "SELECT COUNT(*) FROM anki_cards WHERE deck_id IN ($placeholders) AND suspended = 0 AND (flagged = 1 OR lapses >= 2)",
          ids.toTypedArray(),
        ).use { cur ->
          if (cur.moveToFirst()) totalInMode = cur.getInt(0)
        }
      }

      AnkiStudyMode.CRAM, AnkiStudyMode.QUIZ -> {
        val sql = """
          $baseCardSelect
          WHERE c.deck_id IN ($placeholders) AND c.suspended = 0
          ORDER BY RANDOM()
          LIMIT ?
        """.trimIndent()
        db.rawQuery(sql, (ids + limit.toString()).toTypedArray()).use { cur ->
          while (cur.moveToNext()) cards.add(cursorToCard(cur))
        }
        db.rawQuery(
          "SELECT COUNT(*) FROM anki_cards WHERE deck_id IN ($placeholders) AND suspended = 0",
          ids.toTypedArray(),
        ).use { cur ->
          if (cur.moveToFirst()) totalInMode = cur.getInt(0)
        }
      }
    }

    return AnkiStudyQueue(deck = root, mode = mode, cards = cards, totalInMode = totalInMode)
  }

  fun getQuizChoices(deckId: String, cardId: String, correctLabel: String): List<AnkiQuizChoice> {
    val (_, ids) = getDeckAndSubdeckIds(deckId) ?: return emptyList()
    val placeholders = ids.joinToString(",") { "?" }
    val cleanCorrect = correctLabel.trim().ifEmpty { "(Sin texto)" }.take(140)
    val seen = mutableSetOf(cleanCorrect.lowercase())
    val choices = mutableListOf(AnkiQuizChoice(cardId = cardId, label = cleanCorrect, isCorrect = true))

    val sql = """
      SELECT id, answer_snippet FROM anki_cards
      WHERE deck_id IN ($placeholders)
        AND id != ?
        AND (note_id = '' OR note_id != COALESCE((SELECT note_id FROM anki_cards WHERE id = ?), ''))
        AND suspended = 0
        AND length(trim(answer_snippet)) > 0
      ORDER BY RANDOM()
      LIMIT 24
    """.trimIndent()
    readableDatabase.rawQuery(sql, (ids + listOf(cardId, cardId)).toTypedArray()).use { cur ->
      while (cur.moveToNext() && choices.size < 4) {
        val snippet = cur.getString(1).orEmpty().trim().take(140)
        if (snippet.isNotEmpty() && seen.add(snippet.lowercase())) {
          choices.add(AnkiQuizChoice(cardId = cur.getString(0), label = snippet, isCorrect = false))
        }
      }
    }
    choices.shuffle()
    return choices
  }

  fun answerCard(
    cardId: String,
    rating: Int,
    studyMode: AnkiStudyMode,
    durationMs: Long,
    nowMs: Long = System.currentTimeMillis(),
  ): AnkiAnswerOutcome? {
    val db = writableDatabase
    val current = db.rawQuery("$baseCardSelect WHERE c.id = ?", arrayOf(cardId)).use { cur ->
      if (cur.moveToFirst()) cursorToCard(cur) else null
    } ?: return null

    val prev = AnkiCardSnapshot(
      state = current.state,
      dueAt = current.dueAt,
      intervalDays = current.intervalDays,
      easeFactor = current.easeFactor,
      reps = current.reps,
      lapses = current.lapses,
    )

    val next = if (studyMode == AnkiStudyMode.SRS) {
      AnkiScheduler.computeNext(prev, rating, nowMs)
    } else {
      AnkiScheduler.ScheduleOutcome(
        state = prev.state,
        dueAt = prev.dueAt,
        intervalDays = prev.intervalDays,
        easeFactor = prev.easeFactor,
        reps = prev.reps,
        lapses = prev.lapses,
        delayMs = 0L,
      )
    }

    var reviewId = 0L
    db.beginTransaction()
    try {
      if (studyMode == AnkiStudyMode.SRS) {
        val cv = ContentValues().apply {
          put("state", next.state.name)
          put("due_at", next.dueAt)
          put("interval_days", next.intervalDays)
          put("ease_factor", next.easeFactor)
          put("reps", next.reps)
          put("lapses", next.lapses)
        }
        db.update("anki_cards", cv, "id = ?", arrayOf(cardId))
      }

      db.update(
        "anki_decks",
        ContentValues().apply { put("last_studied_at", nowMs) },
        "id = ?",
        arrayOf(current.deckId),
      )

      val revCv = ContentValues().apply {
        put("card_id", cardId)
        put("deck_id", current.deckId)
        put("rating", rating)
        put("study_mode", studyMode.name)
        put("duration_ms", durationMs.coerceAtLeast(0L))
        put("reviewed_at", nowMs)
        put("day_key", formatDayKey(nowMs))
      }
      reviewId = db.insert("anki_reviews", null, revCv)
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }

    return AnkiAnswerOutcome(
      card = current.copy(
        state = next.state,
        dueAt = next.dueAt,
        intervalDays = next.intervalDays,
        easeFactor = next.easeFactor,
        reps = next.reps,
        lapses = next.lapses,
      ),
      reviewId = reviewId,
      previousSnapshot = prev,
    )
  }

  fun undoReview(cardId: String, reviewId: Long, prev: AnkiCardSnapshot): Boolean {
    val db = writableDatabase
    db.beginTransaction()
    return try {
      val cv = ContentValues().apply {
        put("state", prev.state.name)
        put("due_at", prev.dueAt)
        put("interval_days", prev.intervalDays)
        put("ease_factor", prev.easeFactor)
        put("reps", prev.reps)
        put("lapses", prev.lapses)
      }
      db.update("anki_cards", cv, "id = ?", arrayOf(cardId))
      if (reviewId > 0L) {
        db.delete("anki_reviews", "id = ?", arrayOf(reviewId.toString()))
      }
      db.setTransactionSuccessful()
      true
    } catch (_: Throwable) {
      false
    } finally {
      db.endTransaction()
    }
  }

  fun toggleFlag(cardId: String): Boolean {
    val db = writableDatabase
    var current = 0
    db.rawQuery("SELECT flagged FROM anki_cards WHERE id = ?", arrayOf(cardId)).use { cur ->
      if (cur.moveToFirst()) current = cur.getInt(0)
    }
    val next = if (current == 1) 0 else 1
    db.update("anki_cards", ContentValues().apply { put("flagged", next) }, "id = ?", arrayOf(cardId))
    return next == 1
  }

  fun toggleSuspend(cardId: String): Boolean {
    val db = writableDatabase
    var current = 0
    db.rawQuery("SELECT suspended FROM anki_cards WHERE id = ?", arrayOf(cardId)).use { cur ->
      if (cur.moveToFirst()) current = cur.getInt(0)
    }
    val next = if (current == 1) 0 else 1
    db.update("anki_cards", ContentValues().apply { put("suspended", next) }, "id = ?", arrayOf(cardId))
    return next == 1
  }

  fun deleteCard(cardId: String): Boolean =
    writableDatabase.delete("anki_cards", "id = ?", arrayOf(cardId)) > 0

  fun resetDeckProgress(deckId: String): Int {
    val (_, ids) = getDeckAndSubdeckIds(deckId) ?: return 0
    val placeholders = ids.joinToString(",") { "?" }
    val cv = ContentValues().apply {
      put("state", "NEW")
      put("due_at", 0L)
      put("interval_days", 0.0)
      put("ease_factor", 2.5)
      put("reps", 0)
      put("lapses", 0)
    }
    return writableDatabase.update("anki_cards", cv, "deck_id IN ($placeholders)", ids.toTypedArray())
  }

  fun deleteDeck(deckId: String): Boolean {
    val db = writableDatabase
    var importId: String? = null
    db.rawQuery("SELECT import_id FROM anki_decks WHERE id = ?", arrayOf(deckId)).use { cur ->
      if (cur.moveToFirst()) importId = cur.getString(0)
    }
    val impId = importId ?: return false

    db.delete("anki_decks", "id = ?", arrayOf(deckId))
    db.delete("anki_reviews", "deck_id = ?", arrayOf(deckId))

    var remaining = 0
    db.rawQuery("SELECT COUNT(*) FROM anki_decks WHERE import_id = ?", arrayOf(impId)).use { cur ->
      if (cur.moveToFirst()) remaining = cur.getInt(0)
    }
    if (remaining == 0) {
      db.delete("anki_imports", "id = ?", arrayOf(impId))
      File(mediaRootDir, impId).deleteRecursively()
    }
    return true
  }

  fun createManualCard(
    deckName: String,
    front: String,
    back: String,
    tags: List<String> = emptyList(),
    isCloze: Boolean = false,
  ): AnkiCard {
    val now = System.currentTimeMillis()
    val cleanDeck = deckName.trim().ifEmpty { "Mis Flashcards Lumen" }
    val clozeFlag = isCloze || Regex("""\{\{c\d+::""", RegexOption.IGNORE_CASE).containsMatchIn(front)
    val db = writableDatabase

    var deckId: String? = null
    var importId: String? = null
    db.rawQuery(
      "SELECT id, import_id FROM anki_decks WHERE name = ? COLLATE NOCASE LIMIT 1",
      arrayOf(cleanDeck),
    ).use { cur ->
      if (cur.moveToFirst()) {
        deckId = cur.getString(0)
        importId = cur.getString(1)
      }
    }

    db.beginTransaction()
    val cardId: String
    try {
      if (deckId == null || importId == null) {
        val imp = "manual_${now}_${UUID.randomUUID().toString().take(6)}"
        val dk = "deck_$imp"
        importId = imp
        deckId = dk
        db.insert(
          "anki_imports",
          null,
          ContentValues().apply {
            put("id", imp)
            put("source_file_name", "Creado en LumenPDF")
            put("format_version", "LEGACY_V11")
            put("media_count", 0)
            put("imported_at", now)
          },
        )
        db.insert(
          "anki_decks",
          null,
          ContentValues().apply {
            put("id", dk)
            put("import_id", imp)
            put("anki_deck_id", "manual")
            put("name", cleanDeck)
            put("description", "Mazo creado en LumenPDF")
            put("imported_at", now)
            put("last_studied_at", now)
          },
        )
      }

      val finalImportId = importId
      val finalDeckId = deckId
      val ntId = "nt_${finalImportId}_${if (clozeFlag) "cloze" else "basic"}"
      val hasNt = db.rawQuery("SELECT id FROM anki_notetypes WHERE id = ?", arrayOf(ntId)).use { it.moveToFirst() }
      if (!hasNt) {
        val fieldsJson = if (clozeFlag) """["Text","Extra"]""" else """["Front","Back"]"""
        val tmplArr = JSONArray().put(
          JSONObject().apply {
            put("ord", 0)
            put("name", if (clozeFlag) "Cloze" else "Card 1")
            put("qfmt", if (clozeFlag) "{{cloze:Text}}" else "{{Front}}")
            put("afmt", if (clozeFlag) "{{cloze:Text}}<br><div class=\"extra\">{{Extra}}</div>" else "{{FrontSide}}<hr id=answer>{{Back}}")
          },
        )
        db.insert(
          "anki_notetypes",
          null,
          ContentValues().apply {
            put("id", ntId)
            put("import_id", finalImportId)
            put("anki_model_id", if (clozeFlag) "cloze" else "basic")
            put("name", if (clozeFlag) "Lumen Cloze" else "Lumen Basic")
            put("is_cloze", if (clozeFlag) 1 else 0)
            put("css", "")
            put("field_names_json", fieldsJson)
            put("templates_json", tmplArr.toString())
          },
        )
      }

      val fieldsObj = JSONObject().apply {
        if (clozeFlag) {
          put("Text", front)
          put("Extra", back)
        } else {
          put("Front", front)
          put("Back", back)
        }
      }
      val fieldsJsonStr = fieldsObj.toString()

      // Deduplicate identical manual card in the same deck
      val existingCardId = db.rawQuery(
        "SELECT id FROM anki_cards WHERE deck_id = ? AND fields_json = ? LIMIT 1",
        arrayOf(finalDeckId, fieldsJsonStr),
      ).use { cur ->
        if (cur.moveToFirst()) cur.getString(0) else null
      }

      if (existingCardId != null) {
        cardId = existingCardId
      } else {
        val tagsText = tags.joinToString(" ").trim()
        val searchText = "${AnkiTemplateEngine.stripHtmlToText(front)} ${AnkiTemplateEngine.stripHtmlToText(back)} $tagsText"
          .take(1200)
          .lowercase()
        val noteId = "note_${now}_${UUID.randomUUID().toString().take(6)}"
        val clozeOrds = if (clozeFlag) {
          AnkiTemplateEngine.extractClozeNumbers(front).map { it - 1 }.ifEmpty { listOf(0) }
        } else {
          listOf(0)
        }

        var firstId: String? = null
        for (ordIdx in clozeOrds) {
          val cid = "card_${now}_${ordIdx}_${UUID.randomUUID().toString().take(8)}"
          if (firstId == null) firstId = cid
          val snippet = if (clozeFlag) {
            AnkiTemplateEngine.extractClozeTargetText(front, ordIdx + 1)
              .ifBlank { AnkiTemplateEngine.stripHtmlToText(front) }
              .take(180)
          } else {
            AnkiTemplateEngine.stripHtmlToText(back).take(180)
          }
          db.insert(
            "anki_cards",
            null,
            ContentValues().apply {
              put("id", cid)
              put("import_id", finalImportId)
              put("deck_id", finalDeckId)
              put("notetype_id", ntId)
              put("note_id", noteId)
              put("ord", ordIdx)
              put("fields_json", fieldsJsonStr)
              put("tags_text", tagsText)
              put("search_text", searchText)
              put("answer_snippet", snippet)
              put("state", "NEW")
              put("due_at", 0L)
              put("interval_days", 0.0)
              put("ease_factor", 2.5)
              put("reps", 0)
              put("lapses", 0)
              put("flagged", 0)
              put("suspended", 0)
              put("created_at", now)
            },
          )
        }
        cardId = firstId!!
      }
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }

    return readableDatabase.rawQuery("$baseCardSelect WHERE c.id = ?", arrayOf(cardId)).use { cur ->
      cur.moveToFirst()
      cursorToCard(cur)
    }
  }

  fun browseCards(
    deckId: String?,
    query: String,
    status: AnkiBrowseStatus,
    offset: Int = 0,
    limit: Int = 40,
    nowMs: Long = System.currentTimeMillis(),
  ): AnkiBrowseResult {
    val clauses = mutableListOf("1 = 1")
    val args = mutableListOf<String>()

    if (!deckId.isNullOrBlank()) {
      val pair = getDeckAndSubdeckIds(deckId)
      if (pair != null) {
        val ids = pair.second
        clauses.add("c.deck_id IN (${ids.joinToString(",") { "?" }})")
        args.addAll(ids)
      }
    }

    val cleanQ = query.trim().lowercase()
    if (cleanQ.isNotEmpty()) {
      clauses.add("(c.search_text LIKE ? OR d.name LIKE ?)")
      args.add("%$cleanQ%")
      args.add("%$cleanQ%")
    }

    when (status) {
      AnkiBrowseStatus.NEW -> clauses.add("c.state = 'NEW' AND c.suspended = 0")
      AnkiBrowseStatus.DUE -> {
        clauses.add("c.suspended = 0 AND ((c.state IN ('LEARNING','RELEARNING') AND c.due_at <= ?) OR (c.state = 'REVIEW' AND c.due_at <= ?))")
        args.add((nowMs + 15 * AnkiScheduler.MINUTE_MS).toString())
        args.add(nowMs.toString())
      }
      AnkiBrowseStatus.MATURE -> clauses.add("c.suspended = 0 AND c.state = 'REVIEW' AND c.interval_days >= 21")
      AnkiBrowseStatus.FLAGGED -> clauses.add("c.flagged = 1")
      AnkiBrowseStatus.SUSPENDED -> clauses.add("c.suspended = 1")
      AnkiBrowseStatus.ALL -> Unit
    }

    val where = clauses.joinToString(" AND ")
    val db = readableDatabase
    var total = 0
    db.rawQuery(
      "SELECT COUNT(*) FROM anki_cards c JOIN anki_decks d ON d.id = c.deck_id WHERE $where",
      args.toTypedArray(),
    ).use { cur ->
      if (cur.moveToFirst()) total = cur.getInt(0)
    }

    val cards = mutableListOf<AnkiCard>()
    val listSql = """
      $baseCardSelect
      WHERE $where
      ORDER BY c.flagged DESC, c.due_at ASC, c.id ASC
      LIMIT ? OFFSET ?
    """.trimIndent()
    db.rawQuery(listSql, (args + listOf(limit.toString(), offset.toString())).toTypedArray()).use { cur ->
      while (cur.moveToNext()) cards.add(cursorToCard(cur))
    }

    return AnkiBrowseResult(total = total, offset = offset, limit = limit, cards = cards)
  }

  fun resolveMediaFile(importId: String, filename: String): File? {
    val safeImp = importId.trim()
    if (!Regex("""^[a-zA-Z0-9_-]+$""").matches(safeImp)) return null
    val clean = filename.trim().trimStart('/')
    if (clean.isEmpty() || clean.contains("..")) return null
    var diskFile: String? = null
    readableDatabase.rawQuery(
      "SELECT disk_file FROM anki_media WHERE import_id = ? AND filename_lower = ? LIMIT 1",
      arrayOf(safeImp, clean.lowercase()),
    ).use { cur ->
      if (cur.moveToFirst()) diskFile = cur.getString(0)
    }
    val rel = diskFile ?: return null
    val root = mediaRootDir.canonicalFile
    val candidate = File(File(root, safeImp), rel).canonicalFile
    if (!candidate.path.startsWith(root.path + File.separator)) return null
    return if (candidate.isFile && candidate.exists()) candidate else null
  }

  fun getStudyStats(nowMs: Long = System.currentTimeMillis()): AnkiStudyStats {
    val decks = listDecks(nowMs)
    val db = readableDatabase
    val todayKey = formatDayKey(nowMs)

    var studiedToday = 0
    var correctToday = 0
    db.rawQuery(
      "SELECT COUNT(*), SUM(CASE WHEN rating >= 2 THEN 1 ELSE 0 END) FROM anki_reviews WHERE day_key = ?",
      arrayOf(todayKey),
    ).use { cur ->
      if (cur.moveToFirst()) {
        studiedToday = cur.getInt(0)
        correctToday = cur.getInt(1)
      }
    }

    val startKey = formatDayKey(nowMs - 89L * AnkiScheduler.DAY_MS)
    val byDay = mutableMapOf<String, Pair<Int, Int>>()
    db.rawQuery(
      "SELECT day_key, COUNT(*), SUM(CASE WHEN rating >= 2 THEN 1 ELSE 0 END) FROM anki_reviews WHERE day_key >= ? GROUP BY day_key",
      arrayOf(startKey),
    ).use { cur ->
      while (cur.moveToNext()) {
        byDay[cur.getString(0)] = cur.getInt(1) to cur.getInt(2)
      }
    }

    val heatmap = (89 downTo 0).map { offset ->
      val key = formatDayKey(nowMs - offset.toLong() * AnkiScheduler.DAY_MS)
      val pair = byDay[key]
      AnkiHeatmapDay(dayKey = key, count = pair?.first ?: 0, correct = pair?.second ?: 0)
    }

    var streak = 0
    for (i in 0 until 365) {
      val key = formatDayKey(nowMs - i.toLong() * AnkiScheduler.DAY_MS)
      val cnt = byDay[key]?.first ?: 0
      if (cnt > 0) streak++ else if (i == 0) continue else break
    }

    return AnkiStudyStats(
      totalDecks = decks.size,
      totalCards = decks.sumOf { it.totalCards },
      dueToday = decks.sumOf { it.reviewDueCount + it.learningCount },
      studiedToday = studiedToday,
      correctToday = correctToday,
      accuracyPercent = if (studiedToday > 0) ((correctToday * 100.0) / studiedToday).roundToInt() else 0,
      streakDays = streak,
      matureCards = decks.sumOf { it.matureCount },
      learningCards = decks.sumOf { it.learningCount },
      newCards = decks.sumOf { it.newCount },
      heatmap = heatmap,
    )
  }

  companion object {
    private const val DB_NAME = "lumen_anki.db"
    private const val DB_VERSION = 1
  }
}
