package com.lumenpdf.reader.data

import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.AnnotationTool
import com.lumenpdf.reader.model.NormalizedPoint
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.StickyNote
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LumenBackupPayload(
  val version: Int = 2,
  val exportedAt: Long,
  val collections: List<BackupCollection> = emptyList(),
  val documents: List<BackupDocument> = emptyList(),
  val strokes: List<BackupStroke> = emptyList(),
  val notes: List<BackupNote> = emptyList(),
  val bookmarks: List<BackupBookmark> = emptyList(),
  val readingDays: Map<String, Long> = emptyMap(),
)

@Serializable
data class BackupCollection(
  val id: String,
  val name: String,
  val colorArgb: Int,
  val createdAt: Long,
)

@Serializable
data class BackupDocument(
  val id: String,
  val title: String,
  val sourceUri: String,
  val collectionId: String? = null,
  val currentPage: Int = 0,
  val isFavorite: Boolean = false,
  val totalReadSeconds: Long = 0L,
)

@Serializable
data class BackupStroke(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val tool: String,
  val colorArgb: Int,
  val widthNormalized: Float,
  val alpha: Float,
  val pointsXY: List<Float>,
  val createdAt: Long,
)

@Serializable
data class BackupNote(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val normX: Float,
  val normY: Float,
  val colorArgb: Int,
  val content: String,
  val createdAt: Long,
  val updatedAt: Long,
  val kind: String = "PIN",
)

@Serializable
data class BackupBookmark(
  val id: String,
  val documentId: String,
  val pageIndex: Int,
  val label: String,
  val createdAt: Long,
)

data class BackupRestoreResult(
  val collectionsRestored: Int,
  val annotationsRestored: Int,
  val bookmarksRestored: Int,
)

object BackupSerializer {
  val json: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
  }

  fun encode(payload: LumenBackupPayload): String = json.encodeToString(payload)

  fun decode(rawJson: String): LumenBackupPayload = json.decodeFromString(rawJson)

  fun buildPayload(
    collections: List<PdfCollection>,
    documents: List<PdfDocumentRecord>,
    strokes: List<AnnotationStroke>,
    notes: List<StickyNote>,
    bookmarks: List<PdfBookmark>,
    readingDays: Map<String, Long>,
    nowMs: Long = System.currentTimeMillis(),
  ): LumenBackupPayload {
    return LumenBackupPayload(
      version = 2,
      exportedAt = nowMs,
      collections = collections.map {
        BackupCollection(it.id, it.name, it.colorArgb, it.createdAt)
      },
      documents = documents.map {
        BackupDocument(
          id = it.id,
          title = it.title,
          sourceUri = it.sourceUri,
          collectionId = it.collectionId,
          currentPage = it.currentPage,
          isFavorite = it.isFavorite,
          totalReadSeconds = it.totalReadSeconds,
        )
      },
      strokes = strokes.map { s ->
        val flat = ArrayList<Float>(s.points.size * 2)
        s.points.forEach { pt ->
          flat.add(pt.x)
          flat.add(pt.y)
        }
        BackupStroke(
          id = s.id,
          documentId = s.documentId,
          pageIndex = s.pageIndex,
          tool = s.tool.name,
          colorArgb = s.colorArgb,
          widthNormalized = s.widthNormalized,
          alpha = s.alpha,
          pointsXY = flat,
          createdAt = s.createdAt,
        )
      },
      notes = notes.map {
        BackupNote(
          id = it.id,
          documentId = it.documentId,
          pageIndex = it.pageIndex,
          normX = it.normX,
          normY = it.normY,
          colorArgb = it.colorArgb,
          content = it.content,
          createdAt = it.createdAt,
          updatedAt = it.updatedAt,
          kind = if (it.kind == "TEXT") "TEXT" else "PIN",
        )
      },
      bookmarks = bookmarks.map {
        BackupBookmark(it.id, it.documentId, it.pageIndex, it.label, it.createdAt)
      },
      readingDays = readingDays,
    )
  }

  fun restoreIntoDatabase(db: LumenDatabaseHelper, payload: LumenBackupPayload): BackupRestoreResult {
    payload.collections.forEach { col ->
      db.upsertCollection(PdfCollection(col.id, col.name, col.colorArgb, col.createdAt))
    }

    payload.readingDays.forEach { (day, sec) ->
      db.upsertReadingDay(day, sec)
    }

    // Map backup documentId -> existing local documentId (by exact id, URI, or title)
    val docIdMap = HashMap<String, String>()
    payload.documents.forEach { bDoc ->
      val local = db.getDocumentById(bDoc.id)
        ?: db.findDocumentByUri(bDoc.sourceUri)
        ?: db.findDocumentByTitle(bDoc.title)
      if (local != null) {
        docIdMap[bDoc.id] = local.id
        if (bDoc.isFavorite && !local.isFavorite) {
          db.updateDocumentFavorite(local.id, true)
        }
        if (bDoc.collectionId != null && local.collectionId == null) {
          db.updateDocumentCollection(local.id, bDoc.collectionId)
        }
        if (bDoc.currentPage > local.currentPage && bDoc.currentPage < local.pageCount) {
          db.updateDocumentProgress(local.id, bDoc.currentPage, local.pageCount, System.currentTimeMillis())
        }
      }
    }

    var annotationsRestored = 0
    payload.strokes.forEach { s ->
      val targetDocId = docIdMap[s.documentId] ?: return@forEach
      val pts = mutableListOf<NormalizedPoint>()
      var i = 0
      while (i + 1 < s.pointsXY.size) {
        pts.add(NormalizedPoint(s.pointsXY[i], s.pointsXY[i + 1]))
        i += 2
      }
      val tool = runCatching { AnnotationTool.valueOf(s.tool) }
        .getOrDefault(AnnotationTool.HIGHLIGHTER_FREE)
      db.insertStroke(
        AnnotationStroke(
          id = s.id,
          documentId = targetDocId,
          pageIndex = s.pageIndex,
          tool = tool,
          colorArgb = s.colorArgb,
          widthNormalized = s.widthNormalized,
          alpha = s.alpha,
          points = pts,
          createdAt = s.createdAt,
        ),
      )
      annotationsRestored++
    }

    val existingNotesById = db.getAllNotes().associateBy { it.id }
    payload.notes.forEach { n ->
      val targetDocId = docIdMap[n.documentId] ?: return@forEach
      val localNote = existingNotesById[n.id]
      if (localNote == null || n.updatedAt > localNote.updatedAt) {
        db.upsertNote(
          StickyNote(
            id = n.id,
            documentId = targetDocId,
            pageIndex = n.pageIndex,
            normX = n.normX,
            normY = n.normY,
            colorArgb = n.colorArgb,
            content = n.content,
            createdAt = n.createdAt,
            updatedAt = n.updatedAt,
            kind = if (n.kind == "TEXT") "TEXT" else "PIN",
          ),
        )
        annotationsRestored++
      }
    }

    var bookmarksRestored = 0
    payload.bookmarks.forEach { b ->
      val targetDocId = docIdMap[b.documentId] ?: return@forEach
      db.upsertBookmark(
        PdfBookmark(
          id = b.id,
          documentId = targetDocId,
          pageIndex = b.pageIndex,
          label = b.label,
          createdAt = b.createdAt,
        ),
      )
      bookmarksRestored++
    }

    return BackupRestoreResult(
      collectionsRestored = payload.collections.size,
      annotationsRestored = annotationsRestored,
      bookmarksRestored = bookmarksRestored,
    )
  }
}
