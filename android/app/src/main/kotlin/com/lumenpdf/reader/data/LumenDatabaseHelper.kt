package com.lumenpdf.reader.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lumenpdf.reader.model.AnnotatedPageSummary
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReadingStatsSummary
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.pdf.AnnotationGeometry

class LumenDatabaseHelper(context: Context) : SQLiteOpenHelper(
  context.applicationContext,
  DB_NAME,
  null,
  DB_VERSION,
) {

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
      CREATE TABLE collections (
        id TEXT PRIMARY KEY NOT NULL,
        name TEXT NOT NULL,
        color_argb INTEGER NOT NULL,
        created_at INTEGER NOT NULL
      )
      """.trimIndent(),
    )

    db.execSQL(
      """
      CREATE TABLE documents (
        id TEXT PRIMARY KEY NOT NULL,
        title TEXT NOT NULL,
        source_uri TEXT NOT NULL,
        local_copy_path TEXT,
        collection_id TEXT REFERENCES collections(id) ON DELETE SET NULL,
        page_count INTEGER NOT NULL DEFAULT 0,
        current_page INTEGER NOT NULL DEFAULT 0,
        file_size_bytes INTEGER NOT NULL DEFAULT 0,
        is_favorite INTEGER NOT NULL DEFAULT 0,
        added_at INTEGER NOT NULL,
        last_opened_at INTEGER NOT NULL DEFAULT 0,
        total_read_seconds INTEGER NOT NULL DEFAULT 0,
        format TEXT NOT NULL DEFAULT 'PDF'
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_documents_source_uri ON documents(source_uri)")
    db.execSQL("CREATE INDEX idx_documents_collection ON documents(collection_id)")

    db.execSQL(
      """
      CREATE TABLE strokes (
        id TEXT PRIMARY KEY NOT NULL,
        document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
        page_index INTEGER NOT NULL,
        tool TEXT NOT NULL,
        color_argb INTEGER NOT NULL,
        width_norm REAL NOT NULL,
        alpha REAL NOT NULL,
        points_blob BLOB NOT NULL,
        created_at INTEGER NOT NULL
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_strokes_doc_page ON strokes(document_id, page_index)")

    db.execSQL(
      """
      CREATE TABLE sticky_notes (
        id TEXT PRIMARY KEY NOT NULL,
        document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
        page_index INTEGER NOT NULL,
        norm_x REAL NOT NULL,
        norm_y REAL NOT NULL,
        color_argb INTEGER NOT NULL,
        content TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        updated_at INTEGER NOT NULL,
        kind TEXT NOT NULL DEFAULT 'PIN'
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_notes_doc_page ON sticky_notes(document_id, page_index)")

    db.execSQL(
      """
      CREATE TABLE bookmarks (
        id TEXT PRIMARY KEY NOT NULL,
        document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
        page_index INTEGER NOT NULL,
        label TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        UNIQUE(document_id, page_index)
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX idx_bookmarks_doc ON bookmarks(document_id)")

    db.execSQL(
      """
      CREATE TABLE reading_days (
        day_key TEXT PRIMARY KEY NOT NULL,
        seconds_read INTEGER NOT NULL DEFAULT 0
      )
      """.trimIndent(),
    )

    db.execSQL(
      """
      CREATE TABLE deleted_tombstones (
        id TEXT PRIMARY KEY NOT NULL,
        deleted_at INTEGER NOT NULL
      )
      """.trimIndent(),
    )
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    if (oldVersion < 2) {
      runCatching {
        db.execSQL("ALTER TABLE documents ADD COLUMN total_read_seconds INTEGER NOT NULL DEFAULT 0")
      }
      db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS reading_days (
          day_key TEXT PRIMARY KEY NOT NULL,
          seconds_read INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
      )
    }
    if (oldVersion < 3) {
      runCatching {
        db.execSQL("ALTER TABLE sticky_notes ADD COLUMN kind TEXT NOT NULL DEFAULT 'PIN'")
      }
    }
    if (oldVersion < 4) {
      db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS deleted_tombstones (
          id TEXT PRIMARY KEY NOT NULL,
          deleted_at INTEGER NOT NULL
        )
        """.trimIndent(),
      )
    }
    if (oldVersion < 5) {
      runCatching {
        db.execSQL("ALTER TABLE documents ADD COLUMN format TEXT NOT NULL DEFAULT 'PDF'")
      }
    }
  }

  // --- Collections ---

  fun getAllCollections(): List<PdfCollection> {
    val result = mutableListOf<PdfCollection>()
    readableDatabase.rawQuery(
      "SELECT id, name, color_argb, created_at FROM collections ORDER BY name COLLATE NOCASE ASC",
      null,
    ).use { c ->
      while (c.moveToNext()) {
        result.add(
          PdfCollection(
            id = c.getString(0),
            name = c.getString(1),
            colorArgb = c.getInt(2),
            createdAt = c.getLong(3),
          ),
        )
      }
    }
    return result
  }

  fun upsertCollection(collection: PdfCollection) {
    val values = ContentValues().apply {
      put("id", collection.id)
      put("name", collection.name)
      put("color_argb", collection.colorArgb)
      put("created_at", collection.createdAt)
    }
    writableDatabase.insertWithOnConflict("collections", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun deleteCollection(collectionId: String) {
    val db = writableDatabase
    db.beginTransaction()
    try {
      recordTombstoneInternal(db, collectionId, System.currentTimeMillis())
      db.delete("collections", "id = ?", arrayOf(collectionId))
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  // --- Documents ---

  fun getAllDocuments(): List<PdfDocumentRecord> {
    val result = mutableListOf<PdfDocumentRecord>()
    val sql = """
      SELECT
        d.id, d.title, d.source_uri, d.local_copy_path, d.collection_id,
        d.page_count, d.current_page, d.file_size_bytes, d.is_favorite,
        d.added_at, d.last_opened_at, d.total_read_seconds, d.format,
        (SELECT COUNT(*) FROM strokes s WHERE s.document_id = d.id) AS stroke_cnt,
        (SELECT COUNT(*) FROM sticky_notes n WHERE n.document_id = d.id) AS note_cnt,
        (SELECT COUNT(*) FROM bookmarks b WHERE b.document_id = d.id) AS bm_cnt
      FROM documents d
      ORDER BY d.last_opened_at DESC, d.added_at DESC
    """.trimIndent()
    readableDatabase.rawQuery(sql, null).use { c ->
      while (c.moveToNext()) {
        result.add(
          PdfDocumentRecord(
            id = c.getString(0),
            title = c.getString(1),
            sourceUri = c.getString(2),
            localCopyPath = c.getString(3),
            collectionId = c.getString(4),
            pageCount = c.getInt(5),
            currentPage = c.getInt(6),
            fileSizeBytes = c.getLong(7),
            isFavorite = c.getInt(8) != 0,
            addedAt = c.getLong(9),
            lastOpenedAt = c.getLong(10),
            totalReadSeconds = c.getLong(11),
            format = c.getString(12) ?: "PDF",
            strokeCount = c.getInt(13),
            noteCount = c.getInt(14),
            bookmarkCount = c.getInt(15),
          ),
        )
      }
    }
    return result
  }

  fun getDocumentById(id: String): PdfDocumentRecord? {
    val sql = """
      SELECT
        d.id, d.title, d.source_uri, d.local_copy_path, d.collection_id,
        d.page_count, d.current_page, d.file_size_bytes, d.is_favorite,
        d.added_at, d.last_opened_at, d.total_read_seconds, d.format,
        (SELECT COUNT(*) FROM strokes s WHERE s.document_id = d.id) AS stroke_cnt,
        (SELECT COUNT(*) FROM sticky_notes n WHERE n.document_id = d.id) AS note_cnt,
        (SELECT COUNT(*) FROM bookmarks b WHERE b.document_id = d.id) AS bm_cnt
      FROM documents d
      WHERE d.id = ?
    """.trimIndent()
    readableDatabase.rawQuery(sql, arrayOf(id)).use { c ->
      if (!c.moveToFirst()) return null
      return PdfDocumentRecord(
        id = c.getString(0),
        title = c.getString(1),
        sourceUri = c.getString(2),
        localCopyPath = c.getString(3),
        collectionId = c.getString(4),
        pageCount = c.getInt(5),
        currentPage = c.getInt(6),
        fileSizeBytes = c.getLong(7),
        isFavorite = c.getInt(8) != 0,
        addedAt = c.getLong(9),
        lastOpenedAt = c.getLong(10),
        totalReadSeconds = c.getLong(11),
        format = c.getString(12) ?: "PDF",
        strokeCount = c.getInt(13),
        noteCount = c.getInt(14),
        bookmarkCount = c.getInt(15),
      )
    }
  }

  fun findDocumentByUri(sourceUri: String): PdfDocumentRecord? {
    readableDatabase.rawQuery(
      "SELECT id FROM documents WHERE source_uri = ? LIMIT 1",
      arrayOf(sourceUri),
    ).use { c ->
      if (!c.moveToFirst()) return null
      return getDocumentById(c.getString(0))
    }
  }

  fun findDocumentByTitle(title: String): PdfDocumentRecord? {
    readableDatabase.rawQuery(
      "SELECT id FROM documents WHERE LOWER(title) = LOWER(?) LIMIT 1",
      arrayOf(title),
    ).use { c ->
      if (!c.moveToFirst()) return null
      return getDocumentById(c.getString(0))
    }
  }

  fun insertDocument(doc: PdfDocumentRecord) {
    val values = ContentValues().apply {
      put("id", doc.id)
      put("title", doc.title)
      put("source_uri", doc.sourceUri)
      put("local_copy_path", doc.localCopyPath)
      put("collection_id", doc.collectionId)
      put("page_count", doc.pageCount)
      put("current_page", doc.currentPage)
      put("file_size_bytes", doc.fileSizeBytes)
      put("is_favorite", if (doc.isFavorite) 1 else 0)
      put("added_at", doc.addedAt)
      put("last_opened_at", doc.lastOpenedAt)
      put("total_read_seconds", doc.totalReadSeconds)
      put("format", if (doc.isMarkdown) "MARKDOWN" else "PDF")
    }
    writableDatabase.insertWithOnConflict("documents", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun updateDocumentProgress(documentId: String, currentPage: Int, pageCount: Int, lastOpenedAt: Long) {
    val values = ContentValues().apply {
      put("current_page", currentPage)
      if (pageCount > 0) put("page_count", pageCount)
      put("last_opened_at", lastOpenedAt)
    }
    writableDatabase.update("documents", values, "id = ?", arrayOf(documentId))
  }

  fun addReadingSeconds(documentId: String, dayKey: String, deltaSeconds: Long) {
    if (deltaSeconds <= 0L) return
    val db = writableDatabase
    db.beginTransaction()
    try {
      db.execSQL(
        "UPDATE documents SET total_read_seconds = total_read_seconds + ? WHERE id = ?",
        arrayOf<Any>(deltaSeconds, documentId),
      )
      // Android 6.0–10 (SQLite < 3.24) safe upsert without ON CONFLICT DO UPDATE:
      db.execSQL(
        "INSERT OR IGNORE INTO reading_days(day_key, seconds_read) VALUES(?, 0)",
        arrayOf<Any>(dayKey),
      )
      db.execSQL(
        "UPDATE reading_days SET seconds_read = seconds_read + ? WHERE day_key = ?",
        arrayOf<Any>(deltaSeconds, dayKey),
      )
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  fun getAllReadingDays(): Map<String, Long> {
    val map = linkedMapOf<String, Long>()
    readableDatabase.rawQuery(
      "SELECT day_key, seconds_read FROM reading_days ORDER BY day_key DESC",
      null,
    ).use { c ->
      while (c.moveToNext()) {
        map[c.getString(0)] = c.getLong(1)
      }
    }
    return map
  }

  fun upsertReadingDay(dayKey: String, secondsRead: Long) {
    if (secondsRead <= 0L) return
    val db = writableDatabase
    db.beginTransaction()
    try {
      db.execSQL(
        "INSERT OR IGNORE INTO reading_days(day_key, seconds_read) VALUES(?, 0)",
        arrayOf<Any>(dayKey),
      )
      db.execSQL(
        "UPDATE reading_days SET seconds_read = MAX(seconds_read, ?) WHERE day_key = ?",
        arrayOf<Any>(secondsRead, dayKey),
      )
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  fun updateDocumentReadSecondsMax(documentId: String, remoteSeconds: Long) {
    if (remoteSeconds <= 0L) return
    writableDatabase.execSQL(
      "UPDATE documents SET total_read_seconds = MAX(total_read_seconds, ?) WHERE id = ?",
      arrayOf<Any>(remoteSeconds, documentId),
    )
  }

  fun getReadingStats(todayKey: String = AnnotationGeometry.todayDayKey()): ReadingStatsSummary {
    val days = getAllReadingDays()
    val todaySec = days[todayKey] ?: 0L
    val totalSec = days.values.sum()
    val activeDays = days.filterValues { it >= 30L }.keys
    val streak = AnnotationGeometry.computeStreakDays(activeDays, todayKey)

    var docCount = 0
    var annCount = 0
    readableDatabase.rawQuery("SELECT COUNT(*) FROM documents", null).use { c ->
      if (c.moveToFirst()) docCount = c.getInt(0)
    }
    readableDatabase.rawQuery(
      "SELECT (SELECT COUNT(*) FROM strokes) + (SELECT COUNT(*) FROM sticky_notes)",
      null,
    ).use { c ->
      if (c.moveToFirst()) annCount = c.getInt(0)
    }

    return ReadingStatsSummary(
      todaySeconds = todaySec,
      totalSeconds = totalSec,
      streakDays = streak,
      totalDocuments = docCount,
      totalAnnotations = annCount,
    )
  }

  fun updateDocumentTitle(documentId: String, title: String) {
    val values = ContentValues().apply { put("title", title) }
    writableDatabase.update("documents", values, "id = ?", arrayOf(documentId))
  }

  fun updateDocumentFavorite(documentId: String, favorite: Boolean) {
    val values = ContentValues().apply { put("is_favorite", if (favorite) 1 else 0) }
    writableDatabase.update("documents", values, "id = ?", arrayOf(documentId))
  }

  fun updateDocumentCollection(documentId: String, collectionId: String?) {
    val values = ContentValues().apply { put("collection_id", collectionId) }
    writableDatabase.update("documents", values, "id = ?", arrayOf(documentId))
  }

  fun deleteDocument(documentId: String) {
    writableDatabase.delete("documents", "id = ?", arrayOf(documentId))
  }

  // --- Strokes ---

  fun getStrokesForDocument(documentId: String): Map<Int, List<AnnotationStroke>> {
    val map = linkedMapOf<Int, MutableList<AnnotationStroke>>()
    readableDatabase.rawQuery(
      """
      SELECT id, page_index, tool, color_argb, width_norm, alpha, points_blob, created_at
      FROM strokes
      WHERE document_id = ?
      ORDER BY created_at ASC
      """.trimIndent(),
      arrayOf(documentId),
    ).use { c ->
      while (c.moveToNext()) {
        val pageIndex = c.getInt(1)
        val tool = runCatching { AnnotationTool.valueOf(c.getString(2)) }
          .getOrDefault(AnnotationTool.HIGHLIGHTER_FREE)
        val stroke = AnnotationStroke(
          id = c.getString(0),
          documentId = documentId,
          pageIndex = pageIndex,
          tool = tool,
          colorArgb = c.getInt(3),
          widthNormalized = c.getFloat(4),
          alpha = c.getFloat(5),
          points = AnnotationGeometry.decodePoints(c.getBlob(6)),
          createdAt = c.getLong(7),
        )
        map.getOrPut(pageIndex) { mutableListOf() }.add(stroke)
      }
    }
    return map
  }

  fun getAllStrokes(): List<AnnotationStroke> {
    val result = mutableListOf<AnnotationStroke>()
    readableDatabase.rawQuery(
      """
      SELECT id, document_id, page_index, tool, color_argb, width_norm, alpha, points_blob, created_at
      FROM strokes
      ORDER BY created_at ASC
      """.trimIndent(),
      null,
    ).use { c ->
      while (c.moveToNext()) {
        val tool = runCatching { AnnotationTool.valueOf(c.getString(3)) }
          .getOrDefault(AnnotationTool.HIGHLIGHTER_FREE)
        result.add(
          AnnotationStroke(
            id = c.getString(0),
            documentId = c.getString(1),
            pageIndex = c.getInt(2),
            tool = tool,
            colorArgb = c.getInt(4),
            widthNormalized = c.getFloat(5),
            alpha = c.getFloat(6),
            points = AnnotationGeometry.decodePoints(c.getBlob(7)),
            createdAt = c.getLong(8),
          ),
        )
      }
    }
    return result
  }

  fun insertStroke(stroke: AnnotationStroke) {
    val values = ContentValues().apply {
      put("id", stroke.id)
      put("document_id", stroke.documentId)
      put("page_index", stroke.pageIndex)
      put("tool", stroke.tool.name)
      put("color_argb", stroke.colorArgb)
      put("width_norm", stroke.widthNormalized)
      put("alpha", stroke.alpha)
      put("points_blob", AnnotationGeometry.encodePoints(stroke.points))
      put("created_at", stroke.createdAt)
    }
    writableDatabase.insertWithOnConflict("strokes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun deleteStroke(strokeId: String) {
    val db = writableDatabase
    db.beginTransaction()
    try {
      recordTombstoneInternal(db, strokeId, System.currentTimeMillis())
      db.delete("strokes", "id = ?", arrayOf(strokeId))
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  fun deleteStrokesForPage(documentId: String, pageIndex: Int) {
    val db = writableDatabase
    val now = System.currentTimeMillis()
    db.beginTransaction()
    try {
      db.rawQuery(
        "SELECT id FROM strokes WHERE document_id = ? AND page_index = ?",
        arrayOf(documentId, pageIndex.toString()),
      ).use { c ->
        while (c.moveToNext()) {
          recordTombstoneInternal(db, c.getString(0), now)
        }
      }
      db.delete(
        "strokes",
        "document_id = ? AND page_index = ?",
        arrayOf(documentId, pageIndex.toString()),
      )
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  // --- Sticky Notes ---

  fun getNotesForDocument(documentId: String): Map<Int, List<StickyNote>> {
    val map = linkedMapOf<Int, MutableList<StickyNote>>()
    readableDatabase.rawQuery(
      """
      SELECT id, page_index, norm_x, norm_y, color_argb, content, created_at, updated_at, kind
      FROM sticky_notes
      WHERE document_id = ?
      ORDER BY created_at ASC
      """.trimIndent(),
      arrayOf(documentId),
    ).use { c ->
      while (c.moveToNext()) {
        val pageIndex = c.getInt(1)
        val note = StickyNote(
          id = c.getString(0),
          documentId = documentId,
          pageIndex = pageIndex,
          normX = c.getFloat(2),
          normY = c.getFloat(3),
          colorArgb = c.getInt(4),
          content = c.getString(5),
          createdAt = c.getLong(6),
          updatedAt = c.getLong(7),
          kind = c.getString(8)?.takeIf { it == "TEXT" } ?: "PIN",
        )
        map.getOrPut(pageIndex) { mutableListOf() }.add(note)
      }
    }
    return map
  }

  fun getAllNotes(): List<StickyNote> {
    val result = mutableListOf<StickyNote>()
    readableDatabase.rawQuery(
      """
      SELECT id, document_id, page_index, norm_x, norm_y, color_argb, content, created_at, updated_at, kind
      FROM sticky_notes
      ORDER BY created_at ASC
      """.trimIndent(),
      null,
    ).use { c ->
      while (c.moveToNext()) {
        result.add(
          StickyNote(
            id = c.getString(0),
            documentId = c.getString(1),
            pageIndex = c.getInt(2),
            normX = c.getFloat(3),
            normY = c.getFloat(4),
            colorArgb = c.getInt(5),
            content = c.getString(6),
            createdAt = c.getLong(7),
            updatedAt = c.getLong(8),
            kind = c.getString(9)?.takeIf { it == "TEXT" } ?: "PIN",
          ),
        )
      }
    }
    return result
  }

  fun upsertNote(note: StickyNote) {
    val values = ContentValues().apply {
      put("id", note.id)
      put("document_id", note.documentId)
      put("page_index", note.pageIndex)
      put("norm_x", note.normX)
      put("norm_y", note.normY)
      put("color_argb", note.colorArgb)
      put("content", note.content)
      put("created_at", note.createdAt)
      put("updated_at", note.updatedAt)
      put("kind", if (note.kind == "TEXT") "TEXT" else "PIN")
    }
    writableDatabase.insertWithOnConflict("sticky_notes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun deleteNote(noteId: String) {
    val db = writableDatabase
    db.beginTransaction()
    try {
      recordTombstoneInternal(db, noteId, System.currentTimeMillis())
      db.delete("sticky_notes", "id = ?", arrayOf(noteId))
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  // --- Bookmarks ---

  fun getBookmarksForDocument(documentId: String): List<PdfBookmark> {
    val result = mutableListOf<PdfBookmark>()
    readableDatabase.rawQuery(
      """
      SELECT id, page_index, label, created_at
      FROM bookmarks
      WHERE document_id = ?
      ORDER BY page_index ASC
      """.trimIndent(),
      arrayOf(documentId),
    ).use { c ->
      while (c.moveToNext()) {
        result.add(
          PdfBookmark(
            id = c.getString(0),
            documentId = documentId,
            pageIndex = c.getInt(1),
            label = c.getString(2),
            createdAt = c.getLong(3),
          ),
        )
      }
    }
    return result
  }

  fun getAllBookmarks(): List<PdfBookmark> {
    val result = mutableListOf<PdfBookmark>()
    readableDatabase.rawQuery(
      "SELECT id, document_id, page_index, label, created_at FROM bookmarks ORDER BY page_index ASC",
      null,
    ).use { c ->
      while (c.moveToNext()) {
        result.add(
          PdfBookmark(
            id = c.getString(0),
            documentId = c.getString(1),
            pageIndex = c.getInt(2),
            label = c.getString(3),
            createdAt = c.getLong(4),
          ),
        )
      }
    }
    return result
  }

  fun upsertBookmark(bookmark: PdfBookmark) {
    val values = ContentValues().apply {
      put("id", bookmark.id)
      put("document_id", bookmark.documentId)
      put("page_index", bookmark.pageIndex)
      put("label", bookmark.label)
      put("created_at", bookmark.createdAt)
    }
    writableDatabase.insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
  }

  fun updateBookmarkLabel(documentId: String, pageIndex: Int, newLabel: String) {
    val values = ContentValues().apply { put("label", newLabel) }
    writableDatabase.update(
      "bookmarks",
      values,
      "document_id = ? AND page_index = ?",
      arrayOf(documentId, pageIndex.toString()),
    )
  }

  fun deleteBookmark(documentId: String, pageIndex: Int) {
    val db = writableDatabase
    val now = System.currentTimeMillis()
    db.beginTransaction()
    try {
      db.rawQuery(
        "SELECT id FROM bookmarks WHERE document_id = ? AND page_index = ?",
        arrayOf(documentId, pageIndex.toString()),
      ).use { c ->
        while (c.moveToNext()) {
          recordTombstoneInternal(db, c.getString(0), now)
        }
      }
      db.delete(
        "bookmarks",
        "document_id = ? AND page_index = ?",
        arrayOf(documentId, pageIndex.toString()),
      )
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  // --- Tombstones (prevents resurrection of deleted items during Cloud / Wi-Fi sync) ---

  private fun recordTombstoneInternal(db: SQLiteDatabase, id: String, deletedAt: Long) {
    if (id.isBlank()) return
    db.execSQL(
      "INSERT OR IGNORE INTO deleted_tombstones(id, deleted_at) VALUES(?, 0)",
      arrayOf<Any>(id),
    )
    db.execSQL(
      "UPDATE deleted_tombstones SET deleted_at = MAX(deleted_at, ?) WHERE id = ?",
      arrayOf<Any>(deletedAt, id),
    )
  }

  fun getAllTombstones(): Map<String, Long> {
    val map = linkedMapOf<String, Long>()
    readableDatabase.rawQuery(
      "SELECT id, deleted_at FROM deleted_tombstones ORDER BY deleted_at DESC LIMIT 8000",
      null,
    ).use { c ->
      while (c.moveToNext()) {
        map[c.getString(0)] = c.getLong(1)
      }
    }
    return map
  }

  fun applyTombstonesInCurrentTransaction(tombstones: Map<String, Long>) {
    if (tombstones.isEmpty()) return
    val db = writableDatabase
    for ((id, deletedAt) in tombstones) {
      if (id.isBlank() || deletedAt <= 0L) continue
      recordTombstoneInternal(db, id, deletedAt)
      val tsStr = deletedAt.toString()
      db.delete("collections", "id = ? AND created_at <= ?", arrayOf(id, tsStr))
      db.delete("strokes", "id = ? AND created_at <= ?", arrayOf(id, tsStr))
      db.delete("sticky_notes", "id = ? AND updated_at <= ?", arrayOf(id, tsStr))
      db.delete("bookmarks", "id = ? AND created_at <= ?", arrayOf(id, tsStr))
    }
    // Prune tombstones older than 90 days if count grows large
    val cutoff = System.currentTimeMillis() - 90L * 24L * 60L * 60L * 1000L
    db.execSQL(
      "DELETE FROM deleted_tombstones WHERE deleted_at < ? AND (SELECT COUNT(*) FROM deleted_tombstones) > 4000",
      arrayOf<Any>(cutoff),
    )
  }

  fun buildAnnotatedPageSummaries(
    strokesByPage: Map<Int, List<AnnotationStroke>>,
    notesByPage: Map<Int, List<StickyNote>>,
  ): List<AnnotatedPageSummary> {
    val pages = (strokesByPage.keys + notesByPage.keys).sorted()
    return pages.map { page ->
      val strokes = strokesByPage[page].orEmpty()
      val notes = notesByPage[page].orEmpty()
      val colors = (strokes.map { it.colorArgb } + notes.map { it.colorArgb }).distinct().take(6)
      AnnotatedPageSummary(
        pageIndex = page,
        strokeCount = strokes.size,
        noteCount = notes.size,
        previewColors = colors,
        firstNoteSnippet = notes.firstOrNull()?.content?.take(80),
      )
    }
  }

  companion object {
    private const val DB_NAME = "lumen_pdf.db"
    private const val DB_VERSION = 5
  }
}
