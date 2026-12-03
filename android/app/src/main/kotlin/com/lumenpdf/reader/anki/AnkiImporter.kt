package com.lumenpdf.reader.anki

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import com.github.luben.zstd.RecyclingBufferPool
import com.github.luben.zstd.ZstdInputStreamNoFinalizer
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Single-pass, zero-OOM streaming `.apkg` / `.colpkg` importer for Android.
 * Handles multi-GB Anki decks (both classic `collection.anki2`/`anki21` + JSON `media`
 * AND modern Anki 23.10+ zstd-compressed `collection.anki21b` + zstd Protobuf `media` + zstd media blobs).
 */
class AnkiImporter(
  private val context: Context,
  private val dbHelper: AnkiDatabaseHelper,
) {

  private data class ParsedTemplate(val ord: Int, val name: String, val qfmt: String, val afmt: String)
  private data class ParsedNotetype(
    val id: String,
    val name: String,
    val isCloze: Boolean,
    val css: String,
    val fieldNames: List<String>,
    val templates: List<ParsedTemplate>,
  )

  private fun queryFileName(uri: Uri): String {
    if (uri.scheme == "content") {
      runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return c.getString(idx).orEmpty().ifBlank { "mazo.apkg" }
          }
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "mazo.apkg" } ?: "mazo.apkg"
  }

  private fun copyStreamRaw(input: InputStream, dest: File) {
    val buf = ByteArray(64 * 1024)
    FileOutputStream(dest).use { out ->
      while (true) {
        val n = input.read(buf)
        if (n <= 0) break
        out.write(buf, 0, n)
      }
    }
  }

  fun importFromUri(
    uri: Uri,
    onProgress: (AnkiImportProgress) -> Unit = {},
  ): AnkiImportResult {
    val fileName = queryFileName(uri)
    val importId = "imp_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
    val tmpDir = File(context.cacheDir, "anki_import/$importId").apply { mkdirs() }
    val mediaDir = File(dbHelper.mediaRootDir, importId).apply { mkdirs() }

    fun emit(p: AnkiImportProgress) = runCatching { onProgress(p) }

    emit(
      AnkiImportProgress(
        stage = AnkiImportStage.SCANNING,
        fileName = fileName,
        percent = 2,
        message = "Abriendo $fileName en streaming…",
      ),
    )

    val extractedMediaKeys = HashSet<String>()
    var dbAnki21bFile: File? = null
    var dbAnki21File: File? = null
    var dbAnki2File: File? = null
    var mediaManifestFile: File? = null
    var entriesProcessed = 0
    var lastEmitMs = 0L

    try {
      val rawInput = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")

      // Pass 1 (single pass over potentially multi-GB ZIP!): stream entries directly to disk
      ZipInputStream(BufferedInputStream(rawInput, 64 * 1024)).use { zis ->
        while (true) {
          val entry = zis.nextEntry ?: break
          entriesProcessed++
          val rawName = entry.name.replace('\\', '/').trimStart('/')
          if (!entry.isDirectory && rawName.isNotEmpty()) {
            val baseName = rawName.substringAfterLast('/')
            when {
              baseName == "collection.anki21b" -> {
                // Stream-decompress zstd straight to sqlite file on disk (ZERO RAM bloat & no FinalizerDaemon races!)
                val outSqlite = File(tmpDir, "collection_21b.sqlite")
                AnkiProtobuf.streamCopyAutoDecompressZstd(zis, outSqlite) {
                  ZstdInputStreamNoFinalizer(it, RecyclingBufferPool.INSTANCE)
                }
                dbAnki21bFile = outSqlite
              }
              baseName == "collection.anki21" -> {
                val out = File(tmpDir, "collection.anki21")
                copyStreamRaw(zis, out)
                dbAnki21File = out
              }
              baseName == "collection.anki2" -> {
                val out = File(tmpDir, "collection.anki2")
                copyStreamRaw(zis, out)
                dbAnki2File = out
              }
              baseName == "media" -> {
                val out = File(tmpDir, "media")
                copyStreamRaw(zis, out)
                mediaManifestFile = out
              }
              rawName.all { it.isDigit() } -> {
                val out = File(mediaDir, "$rawName.bin")
                AnkiProtobuf.streamCopyAutoDecompressZstd(zis, out) {
                  ZstdInputStreamNoFinalizer(it, RecyclingBufferPool.INSTANCE)
                }
                extractedMediaKeys.add(rawName)
              }
            }
          }
          zis.closeEntry()

          val now = System.currentTimeMillis()
          if (entriesProcessed == 1 || entriesProcessed % 30 == 0 || now - lastEmitMs > 180L) {
            lastEmitMs = now
            val pct = min(56, 5 + (entriesProcessed / 25).coerceAtMost(51))
            emit(
              AnkiImportProgress(
                stage = AnkiImportStage.EXTRACTING,
                fileName = fileName,
                percent = pct,
                processedEntries = entriesProcessed,
                importedMedia = extractedMediaKeys.size,
                message = "Extrayendo en streaming ($entriesProcessed archivos, ${extractedMediaKeys.size} multimedia)…",
              ),
            )
          }
        }
      }

      val f21b = dbAnki21bFile
      val f21 = dbAnki21File
      val f2 = dbAnki2File
      val (formatVersion, sqliteFile) = when {
        f21b != null && f21b.exists() -> "MODERN_V18_ZSTD" to f21b
        f21 != null && f21.exists() -> "LEGACY_V11" to f21
        f2 != null && f2.exists() -> "LEGACY_V11" to f2
        else -> throw IllegalArgumentException(
          "El archivo no contiene una base de datos de Anki válida (collection.anki2 / anki21 / anki21b).",
        )
      }

      // Parse media manifest (JSON or Zstd Protobuf)
      val mediaMap = LinkedHashMap<String, String>()
      mediaManifestFile?.takeIf { it.exists() }?.let { mf ->
        val parsed = AnkiProtobuf.parseMediaManifest(mf.readBytes()) {
          ZstdInputStreamNoFinalizer(it, RecyclingBufferPool.INSTANCE)
        }
        for ((k, v) in parsed) {
          if (extractedMediaKeys.contains(k)) {
            mediaMap[k] = v
          }
        }
      }

      emit(
        AnkiImportProgress(
          stage = AnkiImportStage.PARSING,
          fileName = fileName,
          percent = 64,
          importedMedia = mediaMap.size,
          message = "Leyendo mazos y plantillas desde SQLite…",
        ),
      )

      val (deckCount, importedCards) = ingestAnkiSqlite(
        sqliteFile = sqliteFile,
        importId = importId,
        sourceFileName = fileName,
        formatVersion = formatVersion,
        mediaMap = mediaMap,
      ) { done, total ->
        val pct = if (total > 0) min(98, 68 + ((done * 30.0) / total).roundToInt()) else 85
        emit(
          AnkiImportProgress(
            stage = AnkiImportStage.INDEXING,
            fileName = fileName,
            percent = pct,
            importedCards = done,
            importedMedia = mediaMap.size,
            message = "Indexando tarjetas ($done / $total)…",
          ),
        )
      }

      tmpDir.deleteRecursively()

      emit(
        AnkiImportProgress(
          stage = AnkiImportStage.DONE,
          fileName = fileName,
          percent = 100,
          importedCards = importedCards,
          importedMedia = mediaMap.size,
          deckCount = deckCount,
          message = "¡Listo! $importedCards tarjetas en $deckCount mazo(s).",
        ),
      )

      return AnkiImportResult(
        importId = importId,
        sourceFileName = fileName,
        deckCount = deckCount,
        importedCards = importedCards,
        importedMedia = mediaMap.size,
        formatVersion = formatVersion,
      )
    } catch (t: Throwable) {
      tmpDir.deleteRecursively()
      mediaDir.deleteRecursively()
      emit(
        AnkiImportProgress(
          stage = AnkiImportStage.ERROR,
          fileName = fileName,
          percent = 0,
          message = t.message ?: "Error al importar el paquete Anki",
        ),
      )
      throw t
    }
  }

  private fun ingestAnkiSqlite(
    sqliteFile: File,
    importId: String,
    sourceFileName: String,
    formatVersion: String,
    mediaMap: Map<String, String>,
    onProgress: (Int, Int) -> Unit,
  ): Pair<Int, Int> {
    val src = SQLiteDatabase.openDatabase(
      sqliteFile.absolutePath,
      null,
      SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    )
    val now = System.currentTimeMillis()
    val dest = dbHelper.writableDatabase

    try {
      val tables = HashSet<String>()
      src.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cur ->
        while (cur.moveToNext()) tables.add(cur.getString(0).orEmpty())
      }

      val decksByAnkiId = LinkedHashMap<String, Pair<String, String>>()
      val notetypesByAnkiId = LinkedHashMap<String, ParsedNotetype>()

      // 1. Read decks (v18 normalized table OR legacy col.decks JSON)
      if ("decks" in tables) {
        src.rawQuery("SELECT id, name FROM decks", null).use { cur ->
          while (cur.moveToNext()) {
            val id = cur.getString(0).orEmpty()
            val name = cur.getString(1).orEmpty().replace("\u001F", "::").trim().ifEmpty { "Default" }
            decksByAnkiId[id] = name to ""
          }
        }
      }
      if (decksByAnkiId.isEmpty() && "col" in tables) {
        src.rawQuery("SELECT decks FROM col LIMIT 1", null).use { cur ->
          if (cur.moveToFirst()) {
            runCatching {
              val obj = JSONObject(cur.getString(0).orEmpty())
              val keys = obj.keys()
              while (keys.hasNext()) {
                val k = keys.next()
                val d = obj.optJSONObject(k) ?: continue
                val id = d.optString("id", k)
                val name = d.optString("name", "Default").replace("\u001F", "::").trim().ifEmpty { "Default" }
                val desc = d.optString("desc", "")
                decksByAnkiId[id] = name to desc
              }
            }
          }
        }
      }

      // 2. Read Notetypes / Models (v18 tables OR legacy col.models JSON)
      if ("notetypes" in tables && "fields" in tables && "templates" in tables) {
        val fieldsByNt = HashMap<String, MutableList<String>>()
        src.rawQuery("SELECT ntid, ord, name FROM fields ORDER BY ntid, ord", null).use { cur ->
          while (cur.moveToNext()) {
            val ntid = cur.getString(0).orEmpty()
            val list = fieldsByNt.getOrPut(ntid) { mutableListOf() }
            list.add(cur.getString(2).orEmpty().ifBlank { "Field ${list.size + 1}" })
          }
        }

        val tmplCols = HashSet<String>()
        src.rawQuery("PRAGMA table_info(templates)", null).use { cur ->
          while (cur.moveToNext()) tmplCols.add(cur.getString(1).orEmpty())
        }
        val hasConfig = "config" in tmplCols
        val hasQfmt = "qfmt" in tmplCols
        val tmplSql = when {
          hasConfig -> "SELECT ntid, ord, name, config FROM templates ORDER BY ntid, ord"
          hasQfmt -> "SELECT ntid, ord, name, qfmt, afmt FROM templates ORDER BY ntid, ord"
          else -> "SELECT ntid, ord, name FROM templates ORDER BY ntid, ord"
        }

        val tmplsByNt = HashMap<String, MutableList<ParsedTemplate>>()
        src.rawQuery(tmplSql, null).use { cur ->
          while (cur.moveToNext()) {
            val ntid = cur.getString(0).orEmpty()
            val ord = cur.getInt(1)
            val name = cur.getString(2).orEmpty().ifBlank { "Card ${ord + 1}" }
            val (qfmt, afmt) = when {
              hasConfig -> {
                val cfg = AnkiProtobuf.parseTemplateConfig(cur.getBlob(3))
                cfg.qfmt to cfg.afmt
              }
              hasQfmt -> cur.getString(3).orEmpty() to cur.getString(4).orEmpty()
              else -> "" to ""
            }
            tmplsByNt.getOrPut(ntid) { mutableListOf() }.add(ParsedTemplate(ord, name, qfmt, afmt))
          }
        }

        src.rawQuery("SELECT id, name, config FROM notetypes", null).use { cur ->
          while (cur.moveToNext()) {
            val id = cur.getString(0).orEmpty()
            val name = cur.getString(1).orEmpty().ifBlank { "Basic" }
            val cfg = AnkiProtobuf.parseNotetypeConfig(cur.getBlob(2))
            val flds = fieldsByNt[id] ?: listOf("Front", "Back")
            val tmpls = tmplsByNt[id] ?: listOf(
              ParsedTemplate(0, "Card 1", "{{${flds.firstOrNull() ?: "Front"}}}", "{{FrontSide}}<hr id=answer>{{${flds.getOrNull(1) ?: flds.firstOrNull() ?: "Back"}}}"),
            )
            val isCloze = cfg.kind == 1 || name.contains("cloze", true) || tmpls.any { it.qfmt.contains("{{cloze:", true) }
            notetypesByAnkiId[id] = ParsedNotetype(id, name, isCloze, cfg.css, flds, tmpls)
          }
        }
      }

      if (notetypesByAnkiId.isEmpty() && "col" in tables) {
        src.rawQuery("SELECT models FROM col LIMIT 1", null).use { cur ->
          if (cur.moveToFirst()) {
            runCatching {
              val obj = JSONObject(cur.getString(0).orEmpty())
              val keys = obj.keys()
              while (keys.hasNext()) {
                val k = keys.next()
                val m = obj.optJSONObject(k) ?: continue
                val id = m.optString("id", k)
                val name = m.optString("name", "Basic")
                val fldsArr = m.optJSONArray("flds")
                val fldsIndexed = mutableListOf<Pair<Int, String>>()
                if (fldsArr != null) {
                  for (i in 0 until fldsArr.length()) {
                    val f = fldsArr.optJSONObject(i) ?: continue
                    fldsIndexed.add(f.optInt("ord", i) to f.optString("name", "Field ${i + 1}"))
                  }
                }
                val flds = fldsIndexed.sortedBy { it.first }.map { it.second }.ifEmpty { listOf("Front", "Back") }

                val tmplsArr = m.optJSONArray("tmpls")
                val tmpls = mutableListOf<ParsedTemplate>()
                if (tmplsArr != null) {
                  for (i in 0 until tmplsArr.length()) {
                    val t = tmplsArr.optJSONObject(i) ?: continue
                    tmpls.add(
                      ParsedTemplate(
                        ord = t.optInt("ord", i),
                        name = t.optString("name", "Card ${i + 1}"),
                        qfmt = t.optString("qfmt", "{{${flds.first()}}}"),
                        afmt = t.optString("afmt", "{{FrontSide}}<hr id=answer>{{${flds.getOrNull(1) ?: flds.first()}}}"),
                      ),
                    )
                  }
                }
                val sortedTmpls = tmpls.sortedBy { it.ord }.ifEmpty {
                  listOf(ParsedTemplate(0, "Card 1", "{{Front}}", "{{FrontSide}}<hr id=answer>{{Back}}"))
                }
                val isCloze = m.optInt("type", 0) == 1 || name.contains("cloze", true) || sortedTmpls.any { it.qfmt.contains("{{cloze:", true) }
                notetypesByAnkiId[id] = ParsedNotetype(id, name, isCloze, m.optString("css", ""), flds, sortedTmpls)
              }
            }
          }
        }
      }

      var totalCardsInPkg = 0
      src.rawQuery("SELECT COUNT(*) FROM cards", null).use { cur ->
        if (cur.moveToFirst()) totalCardsInPkg = cur.getInt(0)
      }

      val cardColumns = HashSet<String>()
      src.rawQuery("PRAGMA table_info(cards)", null).use { cur ->
        while (cur.moveToNext()) cardColumns.add(cur.getString(1).orEmpty())
      }
      val hasOdid = "odid" in cardColumns
      val resolvedDidExpr = if (hasOdid) "CASE WHEN c.odid > 0 THEN c.odid ELSE c.did END" else "c.did"

      val usedDeckIds = LinkedHashSet<String>()
      src.rawQuery("SELECT $resolvedDidExpr AS home_did, COUNT(*) FROM cards c GROUP BY home_did", null).use { cur ->
        while (cur.moveToNext()) {
          if (cur.getInt(1) > 0) usedDeckIds.add(cur.getString(0).orEmpty())
        }
      }

      var colCrtSec = now / 1000L
      if ("col" in tables) {
        src.rawQuery("SELECT crt FROM col LIMIT 1", null).use { cur ->
          if (cur.moveToFirst() && cur.getLong(0) > 0L) colCrtSec = cur.getLong(0)
        }
      }

      val fallbackBase = sourceFileName.replace(Regex("""\.(apkg|colpkg)$""", RegexOption.IGNORE_CASE), "").trim().ifEmpty { "Mazo Anki" }
      val localDeckIdByAnkiId = HashMap<String, String>()
      val localNtIdByAnkiId = HashMap<String, String>()
      val fallbackNtId = "nt_${importId}_fallback"

      dest.beginTransaction()
      try {
        dest.insert(
          "anki_imports",
          null,
          ContentValues().apply {
            put("id", importId)
            put("source_file_name", sourceFileName)
            put("format_version", formatVersion)
            put("media_count", mediaMap.size)
            put("imported_at", now)
          },
        )

        for (ankiDid in usedDeckIds) {
          val meta = decksByAnkiId[ankiDid]
          var name = meta?.first ?: fallbackBase
          if (name == "Default" && usedDeckIds.size == 1) name = fallbackBase
          val localId = "deck_${importId}_$ankiDid"
          localDeckIdByAnkiId[ankiDid] = localId
          dest.insert(
            "anki_decks",
            null,
            ContentValues().apply {
              put("id", localId)
              put("import_id", importId)
              put("anki_deck_id", ankiDid)
              put("name", name)
              put("description", meta?.second.orEmpty())
              put("imported_at", now)
              put("last_studied_at", 0L)
            },
          )
        }

        for ((ankiMid, nt) in notetypesByAnkiId) {
          val localNt = "nt_${importId}_$ankiMid"
          localNtIdByAnkiId[ankiMid] = localNt
          val fldsArr = JSONArray().apply { nt.fieldNames.forEach { put(it) } }
          val tmplsArr = JSONArray().apply {
            nt.templates.forEach { t ->
              put(
                JSONObject().apply {
                  put("ord", t.ord)
                  put("name", t.name)
                  put("qfmt", t.qfmt)
                  put("afmt", t.afmt)
                },
              )
            }
          }
          dest.insert(
            "anki_notetypes",
            null,
            ContentValues().apply {
              put("id", localNt)
              put("import_id", importId)
              put("anki_model_id", ankiMid)
              put("name", nt.name)
              put("is_cloze", if (nt.isCloze) 1 else 0)
              put("css", nt.css)
              put("field_names_json", fldsArr.toString())
              put("templates_json", tmplsArr.toString())
            },
          )
        }

        dest.insert(
          "anki_notetypes",
          null,
          ContentValues().apply {
            put("id", fallbackNtId)
            put("import_id", importId)
            put("anki_model_id", "fallback")
            put("name", "Basic")
            put("is_cloze", 0)
            put("css", "")
            put("field_names_json", """["Front","Back"]""")
            put("templates_json", """[{"ord":0,"name":"Card 1","qfmt":"{{Front}}","afmt":"{{FrontSide}}<hr id=answer>{{Back}}"}]""")
          },
        )

        val mediaStmt = dest.compileStatement(
          "INSERT OR REPLACE INTO anki_media (import_id, filename, filename_lower, disk_file) VALUES (?, ?, ?, ?)",
        )
        for ((zipKey, origName) in mediaMap) {
          mediaStmt.clearBindings()
          mediaStmt.bindString(1, importId)
          mediaStmt.bindString(2, origName)
          mediaStmt.bindString(3, origName.lowercase())
          mediaStmt.bindString(4, "$zipKey.bin")
          mediaStmt.executeInsert()
        }
        mediaStmt.close()

        dest.setTransactionSuccessful()
      } finally {
        dest.endTransaction()
      }

      // 3. Stream Cards + Notes in paginated 500-row transactions
      val cardStmt = dest.compileStatement(
        """
        INSERT OR REPLACE INTO anki_cards (
          id, import_id, deck_id, notetype_id, note_id, ord,
          fields_json, tags_text, search_text, answer_snippet,
          state, due_at, interval_days, ease_factor, reps, lapses,
          flagged, suspended, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent(),
      )

      val batchSize = 500
      var lastCardId = Long.MIN_VALUE
      var importedCards = 0

      try {
        while (true) {
          val sql = """
            SELECT
              c.id, c.nid, $resolvedDidExpr AS home_did, c.ord, c.type, c.queue, c.due, c.ivl,
              c.factor, c.reps, c.lapses, c.flags,
              n.mid, n.flds, n.tags
            FROM cards c
            JOIN notes n ON n.id = c.nid
            WHERE c.id > ?
            ORDER BY c.id ASC
            LIMIT $batchSize
          """.trimIndent()

          var batchCount = 0
          src.rawQuery(sql, arrayOf(lastCardId.toString())).use { cur ->
            if (!cur.moveToFirst()) return@use
            dest.beginTransaction()
            try {
              do {
                batchCount++
                lastCardId = cur.getLong(0)
                val ankiDid = cur.getString(2).orEmpty()
                val localDeckId = localDeckIdByAnkiId[ankiDid] ?: continue
                val ankiMid = cur.getString(12).orEmpty()
                val nt = notetypesByAnkiId[ankiMid]
                val localNtId = localNtIdByAnkiId[ankiMid] ?: fallbackNtId

                val rawFields = cur.getString(13).orEmpty().split("\u001F")
                val fieldNames = nt?.fieldNames ?: listOf("Front", "Back")
                val fieldsObj = JSONObject()
                val maxLen = max(fieldNames.size, rawFields.size)
                for (i in 0 until maxLen) {
                  val fname = fieldNames.getOrNull(i) ?: "Field${i + 1}"
                  fieldsObj.put(fname, rawFields.getOrNull(i).orEmpty())
                }

                val tagsClean = cur.getString(14).orEmpty().trim()
                val searchText = buildString {
                  for (f in rawFields) {
                    val plain = AnkiTemplateEngine.stripHtmlToText(f)
                    if (plain.isNotEmpty()) {
                      if (isNotEmpty()) append(' ')
                      append(plain)
                    }
                  }
                  if (tagsClean.isNotEmpty()) {
                    append(' ')
                    append(tagsClean)
                  }
                }.take(1200).lowercase()

                val cardOrd = cur.getInt(3)
                val answerSnippet = if (nt?.isCloze == true) {
                  val targetCloze = AnkiTemplateEngine.extractClozeTargetText(
                    rawFields.getOrNull(0).orEmpty(),
                    cardOrd + 1,
                  )
                  (targetCloze.ifBlank { AnkiTemplateEngine.stripHtmlToText(rawFields.getOrNull(0).orEmpty()) }).take(180)
                } else {
                  val answerSource = rawFields.getOrNull(1) ?: rawFields.getOrNull(0).orEmpty()
                  AnkiTemplateEngine.stripHtmlToText(answerSource).take(180)
                }

                val ctype = cur.getInt(4)
                val cqueue = cur.getInt(5)
                val cdue = cur.getLong(6)
                val civl = cur.getInt(7)
                val cfactor = cur.getInt(8)
                val creps = cur.getInt(9)
                val clapses = cur.getInt(10)
                val cflags = cur.getInt(11)

                var state = "NEW"
                var dueAt = 0L
                var intervalDays = 0.0
                val normalizedIntervalDays = when {
                  civl < 0 -> max(0.01, abs(civl) / 86_400.0)
                  civl > 0 -> civl.toDouble()
                  else -> 1.0
                }
                when (ctype) {
                  2 -> {
                    state = "REVIEW"
                    intervalDays = normalizedIntervalDays
                    dueAt = if (cdue in 0L..99_999L) (colCrtSec + cdue * 86_400L) * 1000L else now
                  }
                  1 -> {
                    state = "LEARNING"
                    dueAt = when {
                      cqueue == 3 && cdue in 0L..99_999L -> (colCrtSec + cdue * 86_400L) * 1000L
                      cdue > 1_000_000_000L -> cdue * 1000L
                      else -> now
                    }
                  }
                  3 -> {
                    state = "RELEARNING"
                    intervalDays = normalizedIntervalDays
                    dueAt = when {
                      cqueue == 3 && cdue in 0L..99_999L -> (colCrtSec + cdue * 86_400L) * 1000L
                      cdue > 1_000_000_000L -> cdue * 1000L
                      else -> now
                    }
                  }
                }
                val easeFactor = if (cfactor >= 1300) min(3.5, cfactor / 1000.0) else 2.5

                cardStmt.clearBindings()
                cardStmt.bindString(1, "card_${importId}_${cur.getString(0)}")
                cardStmt.bindString(2, importId)
                cardStmt.bindString(3, localDeckId)
                cardStmt.bindString(4, localNtId)
                cardStmt.bindString(5, cur.getString(1).orEmpty())
                cardStmt.bindLong(6, cardOrd.toLong())
                cardStmt.bindString(7, fieldsObj.toString())
                cardStmt.bindString(8, tagsClean)
                cardStmt.bindString(9, searchText)
                cardStmt.bindString(10, answerSnippet)
                cardStmt.bindString(11, state)
                cardStmt.bindLong(12, dueAt)
                cardStmt.bindDouble(13, intervalDays)
                cardStmt.bindDouble(14, easeFactor)
                cardStmt.bindLong(15, creps.toLong())
                cardStmt.bindLong(16, clapses.toLong())
                cardStmt.bindLong(17, if ((cflags and 0x07) > 0) 1L else 0L)
                cardStmt.bindLong(18, if (cqueue == -1) 1L else 0L)
                cardStmt.bindLong(19, now)
                cardStmt.executeInsert()
                importedCards++
              } while (cur.moveToNext())
              dest.setTransactionSuccessful()
            } finally {
              dest.endTransaction()
            }
          }

          onProgress(importedCards, totalCardsInPkg)
          if (batchCount < batchSize) break
        }
      } finally {
        cardStmt.close()
      }

      return localDeckIdByAnkiId.size to importedCards
    } finally {
      src.close()
    }
  }
}
