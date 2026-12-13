package com.lumenpdf.reader.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.lumenpdf.reader.markdown.MarkdownEngine
import com.lumenpdf.reader.markdown.MarkdownPdfConverter
import com.lumenpdf.reader.model.AnnotationStroke
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReadingStatsSummary
import com.lumenpdf.reader.model.StickyNote
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.pdf.SamplePdfGenerator
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class LumenRepository(
  private val context: Context,
  private val db: LumenDatabaseHelper,
) {

  private val _documents = MutableStateFlow<List<PdfDocumentRecord>>(emptyList())
  val documents: StateFlow<List<PdfDocumentRecord>> = _documents.asStateFlow()

  private val _collections = MutableStateFlow<List<PdfCollection>>(emptyList())
  val collections: StateFlow<List<PdfCollection>> = _collections.asStateFlow()

  private val _readingStats = MutableStateFlow(ReadingStatsSummary())
  val readingStats: StateFlow<ReadingStatsSummary> = _readingStats.asStateFlow()

  private val thumbnailDir: File
    get() = File(context.filesDir, "thumbnails").apply { mkdirs() }

  private val localPdfDir: File
    get() = File(context.filesDir, "pdfs").apply { mkdirs() }

  suspend fun refreshLibrary() = withContext(Dispatchers.IO) {
    _collections.value = db.getAllCollections()
    _documents.value = db.getAllDocuments()
    _readingStats.value = db.getReadingStats()
  }

  suspend fun ensureWelcomeGuideIfEmpty() = withContext(Dispatchers.IO) {
    val existing = db.getAllDocuments()
    if (existing.isNotEmpty()) {
      _collections.value = db.getAllCollections()
      _documents.value = existing
      _readingStats.value = db.getReadingStats()
      return@withContext
    }
    createWelcomeGuideDocument()
    refreshLibrary()
  }

  suspend fun createWelcomeGuideDocument(): PdfDocumentRecord = withContext(Dispatchers.IO) {
    val file = SamplePdfGenerator.createWelcomeGuidePdf(context)
    val uriString = Uri.fromFile(file).toString()
    db.findDocumentByUri(uriString)?.let { existing ->
      refreshLibrary()
      return@withContext existing
    }
    val id = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val pageCount = inspectAndSaveThumbnail(id, localFile = file, uri = null)
    val doc = PdfDocumentRecord(
      id = id,
      title = "Guía rápida de LumenPDF 2.0",
      sourceUri = uriString,
      localCopyPath = file.absolutePath,
      collectionId = null,
      pageCount = pageCount,
      currentPage = 0,
      fileSizeBytes = file.length(),
      isFavorite = true,
      addedAt = now,
      lastOpenedAt = now,
    )
    db.insertDocument(doc)
    refreshLibrary()
    doc
  }

  fun getThumbnailFile(documentId: String): File = File(thumbnailDir, "$documentId.jpg")

  suspend fun getDocumentById(documentId: String): PdfDocumentRecord? = withContext(Dispatchers.IO) {
    db.getDocumentById(documentId)
  }

  suspend fun importPdfUri(
    uri: Uri,
    collectionId: String? = null,
    forceLocalCopy: Boolean = false,
    mimeHint: String? = null,
  ): Result<PdfDocumentRecord> = withContext(Dispatchers.IO) {
    runCatching {
      val uriString = uri.toString()
      db.findDocumentByUri(uriString)?.let { existing ->
        return@runCatching existing
      }

      var hasPersistableGrant = false
      if (!forceLocalCopy && uri.scheme == "content") {
        hasPersistableGrant = runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
          true
        }.getOrDefault(false)
      }

      val (displayName, reportedSize) = queryUriMetadata(uri)
      val mime = runCatching { context.contentResolver.getType(uri).orEmpty() }.getOrDefault("")
      val combinedMime = "$mime ${mimeHint.orEmpty()}"
      val isMd = MarkdownEngine.isMarkdownFileName(displayName) ||
        MarkdownEngine.isMarkdownFileName(uriString) ||
        combinedMime.contains("markdown", ignoreCase = true)

      val id = UUID.randomUUID().toString()

      if (isMd) {
        val dest = File(localPdfDir, "$id.md")
        context.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(dest).use { output ->
            input.copyTo(output, bufferSize = 32 * 1024)
          }
        } ?: throw IllegalStateException("No se pudo leer el archivo Markdown seleccionado.")

        val rawMd = dest.readText(Charsets.UTF_8)
        val parsed = MarkdownEngine.parse(rawMd)
        val cleanMdTitle = displayName
          .replace(Regex("""\.(md|markdown|mdown)$""", RegexOption.IGNORE_CASE), "")
          .trim()
          .ifEmpty { parsed.frontmatter.title ?: "Documento Markdown" }

        runCatching {
          MarkdownPdfConverter.saveMarkdownThumbnail(cleanMdTitle, rawMd, getThumbnailFile(id))
        }

        val now = System.currentTimeMillis()
        val mdRecord = PdfDocumentRecord(
          id = id,
          title = cleanMdTitle,
          sourceUri = uriString,
          localCopyPath = dest.absolutePath,
          format = "MARKDOWN",
          collectionId = collectionId,
          pageCount = parsed.virtualPageCount,
          currentPage = 0,
          fileSizeBytes = dest.length().takeIf { it > 0L } ?: reportedSize,
          isFavorite = false,
          addedAt = now,
          lastOpenedAt = now,
        )
        db.insertDocument(mdRecord)
        refreshLibrary()
        return@runCatching mdRecord
      }

      var localCopyFile: File? = null
      if (!hasPersistableGrant || forceLocalCopy || uri.scheme != "content") {
        val dest = File(localPdfDir, "$id.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(dest).use { output ->
            input.copyTo(output, bufferSize = 32 * 1024)
          }
        } ?: throw IllegalStateException("No se pudo leer el archivo PDF seleccionado.")
        localCopyFile = dest
      }

      val pageCount = inspectAndSaveThumbnail(
        documentId = id,
        localFile = localCopyFile,
        uri = if (localCopyFile == null) uri else null,
      )
      // Allow importing password-protected PDFs (pageCount == -1 sentinel) so Reader can prompt to unlock via PDFBox!
      if (pageCount == 0) {
        localCopyFile?.delete()
        throw IllegalStateException("El archivo seleccionado no es un PDF válido.")
      }
      val resolvedPageCount = pageCount.coerceAtLeast(0)

      val now = System.currentTimeMillis()
      val cleanTitle = displayName
        .removeSuffix(".pdf")
        .removeSuffix(".PDF")
        .trim()
        .ifEmpty { "Documento PDF" }

      val record = PdfDocumentRecord(
        id = id,
        title = cleanTitle,
        sourceUri = uriString,
        localCopyPath = localCopyFile?.absolutePath,
        collectionId = collectionId,
        pageCount = resolvedPageCount,
        currentPage = 0,
        fileSizeBytes = localCopyFile?.length() ?: reportedSize,
        isFavorite = false,
        addedAt = now,
        lastOpenedAt = now,
      )
      db.insertDocument(record)
      refreshLibrary()
      record
    }
  }

  suspend fun importMultipleUris(
    uris: List<Uri>,
    collectionId: String? = null,
  ): Int = withContext(Dispatchers.IO) {
    var imported = 0
    for (uri in uris) {
      if (importPdfUri(uri, collectionId = collectionId).isSuccess) {
        imported++
      }
    }
    refreshLibrary()
    imported
  }

  suspend fun importFolderTree(
    treeUri: Uri,
    collectionId: String? = null,
  ): Int = withContext(Dispatchers.IO) {
    runCatching {
      context.contentResolver.takePersistableUriPermission(
        treeUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext 0
    val pdfUris = mutableListOf<Uri>()
    collectPdfFiles(root, pdfUris, maxFiles = 200)
    var imported = 0
    for (uri in pdfUris) {
      val exists = db.findDocumentByUri(uri.toString()) != null
      if (!exists && importPdfUri(uri, collectionId = collectionId).isSuccess) {
        imported++
      }
    }
    refreshLibrary()
    imported
  }

  private fun collectPdfFiles(dir: DocumentFile, out: MutableList<Uri>, maxFiles: Int) {
    if (out.size >= maxFiles) return
    val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
    for (child in children) {
      if (out.size >= maxFiles) return
      if (child.isDirectory) {
        collectPdfFiles(child, out, maxFiles)
      } else {
        val name = child.name.orEmpty()
        val mime = child.type.orEmpty()
        if (mime.equals("application/pdf", ignoreCase = true) ||
          mime.contains("markdown", ignoreCase = true) ||
          name.endsWith(".pdf", ignoreCase = true) ||
          MarkdownEngine.isMarkdownFileName(name)
        ) {
          out.add(child.uri)
        }
      }
    }
  }

  private fun queryUriMetadata(uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Documento"
    var size = 0L
    runCatching {
      context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
      )?.use { cursor ->
        if (cursor.moveToFirst()) {
          val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
          if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
        }
      }
    }
    return name to size
  }

  private fun inspectAndSaveThumbnail(
    documentId: String,
    localFile: File?,
    uri: Uri?,
  ): Int {
    val pfd: ParcelFileDescriptor = try {
      when {
        localFile != null -> ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
        uri != null -> context.contentResolver.openFileDescriptor(uri, "r")
        else -> null
      } ?: return 0
    } catch (_: Throwable) {
      return 0
    }

    return pfd.use { descriptor ->
      try {
        PdfRenderer(descriptor).use { renderer ->
          val count = renderer.pageCount
          if (count > 0) {
            renderer.openPage(0).use { page ->
              val thumbW = 320
              val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
              val thumbH = (thumbW * aspect).toInt().coerceIn(180, 520)
              val bmp = Bitmap.createBitmap(thumbW, thumbH, Bitmap.Config.ARGB_8888)
              try {
                Canvas(bmp).drawColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                FileOutputStream(getThumbnailFile(documentId)).use { out ->
                  bmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
                }
              } finally {
                bmp.recycle()
              }
            }
          }
          count
        }
      } catch (_: SecurityException) {
        // Password-protected PDF: sentinel -1 allows import so ReaderScreen can unlock with PDFBox
        -1
      } catch (_: Throwable) {
        0
      }
    }
  }

  // --- Document management & Reading Time ---

  suspend fun updateProgress(documentId: String, currentPage: Int, pageCount: Int) =
    withContext(Dispatchers.IO) {
      db.updateDocumentProgress(documentId, currentPage, pageCount, System.currentTimeMillis())
      refreshLibrary()
    }

  suspend fun recordReadingSeconds(documentId: String, deltaSeconds: Long) =
    withContext(Dispatchers.IO) {
      if (deltaSeconds <= 0L) return@withContext
      db.addReadingSeconds(documentId, AnnotationGeometry.todayDayKey(), deltaSeconds)
      _readingStats.value = db.getReadingStats()
    }

  suspend fun renameDocument(documentId: String, newTitle: String) = withContext(Dispatchers.IO) {
    val trimmed = newTitle.trim()
    if (trimmed.isNotEmpty()) {
      db.updateDocumentTitle(documentId, trimmed)
      refreshLibrary()
    }
  }

  suspend fun toggleFavorite(documentId: String, favorite: Boolean) = withContext(Dispatchers.IO) {
    db.updateDocumentFavorite(documentId, favorite)
    refreshLibrary()
  }

  suspend fun assignCollection(documentId: String, collectionId: String?) = withContext(Dispatchers.IO) {
    db.updateDocumentCollection(documentId, collectionId)
    refreshLibrary()
  }

  suspend fun deleteDocument(document: PdfDocumentRecord) = withContext(Dispatchers.IO) {
    db.deleteDocument(document.id)
    getThumbnailFile(document.id).delete()
    document.localCopyPath?.let { path ->
      runCatching { File(path).delete() }
    }
    refreshLibrary()
  }

  // --- Collections ---

  suspend fun createCollection(name: String, colorArgb: Int): PdfCollection = withContext(Dispatchers.IO) {
    val col = PdfCollection(
      id = UUID.randomUUID().toString(),
      name = name.trim().ifEmpty { "Colección" },
      colorArgb = colorArgb,
      createdAt = System.currentTimeMillis(),
    )
    db.upsertCollection(col)
    refreshLibrary()
    col
  }

  suspend fun deleteCollection(collectionId: String) = withContext(Dispatchers.IO) {
    db.deleteCollection(collectionId)
    refreshLibrary()
  }

  // --- Annotations, Notes, Bookmarks ---

  suspend fun loadStrokes(documentId: String): Map<Int, List<AnnotationStroke>> =
    withContext(Dispatchers.IO) { db.getStrokesForDocument(documentId) }

  suspend fun saveStroke(stroke: AnnotationStroke) = withContext(Dispatchers.IO) {
    db.insertStroke(stroke)
  }

  suspend fun deleteStroke(strokeId: String) = withContext(Dispatchers.IO) {
    db.deleteStroke(strokeId)
  }

  suspend fun clearPageStrokes(documentId: String, pageIndex: Int) = withContext(Dispatchers.IO) {
    db.deleteStrokesForPage(documentId, pageIndex)
  }

  suspend fun loadNotes(documentId: String): Map<Int, List<StickyNote>> =
    withContext(Dispatchers.IO) { db.getNotesForDocument(documentId) }

  suspend fun saveNote(note: StickyNote) = withContext(Dispatchers.IO) {
    db.upsertNote(note)
  }

  suspend fun deleteNote(noteId: String) = withContext(Dispatchers.IO) {
    db.deleteNote(noteId)
  }

  suspend fun loadBookmarks(documentId: String): List<PdfBookmark> =
    withContext(Dispatchers.IO) { db.getBookmarksForDocument(documentId) }

  suspend fun saveBookmark(bookmark: PdfBookmark) = withContext(Dispatchers.IO) {
    db.upsertBookmark(bookmark)
  }

  suspend fun updateBookmarkLabel(documentId: String, pageIndex: Int, newLabel: String) =
    withContext(Dispatchers.IO) {
      val trimmed = newLabel.trim()
      if (trimmed.isNotEmpty()) {
        db.updateBookmarkLabel(documentId, pageIndex, trimmed)
      }
    }

  suspend fun deleteBookmark(documentId: String, pageIndex: Int) = withContext(Dispatchers.IO) {
    db.deleteBookmark(documentId, pageIndex)
  }

  // --- Backup & Restore ---

  suspend fun exportBackupToUri(destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val payload = BackupSerializer.buildPayload(
        collections = db.getAllCollections(),
        documents = db.getAllDocuments(),
        strokes = db.getAllStrokes(),
        notes = db.getAllNotes(),
        bookmarks = db.getAllBookmarks(),
        readingDays = db.getAllReadingDays(),
        deletedIds = db.getAllTombstones(),
      )
      val encoded = BackupSerializer.encode(payload)
      context.contentResolver.openOutputStream(destinationUri)?.use { out ->
        out.write(encoded.toByteArray(Charsets.UTF_8))
      } ?: throw IllegalStateException("No se pudo abrir el archivo de destino.")
    }
  }

  suspend fun importBackupFromUri(sourceUri: Uri): Result<BackupRestoreResult> = withContext(Dispatchers.IO) {
    runCatching {
      val raw = context.contentResolver.openInputStream(sourceUri)?.use { input ->
        input.bufferedReader(Charsets.UTF_8).readText()
      } ?: throw IllegalStateException("No se pudo leer el archivo de respaldo.")
      val payload = BackupSerializer.decode(raw)
      val result = BackupSerializer.restoreIntoDatabase(db, payload)
      refreshLibrary()
      result
    }
  }

  data class DriveSyncOutcome(
    val displayName: String,
    val annotationsMerged: Int,
    val bookmarksMerged: Int,
    val wroteBackToCloud: Boolean,
  )

  suspend fun syncBidirectionallyWithUri(syncUri: Uri): Result<DriveSyncOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      // Request persistent read + write access so 1-tap sync keeps working across app restarts
      runCatching {
        context.contentResolver.takePersistableUriPermission(
          syncUri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      }.onFailure {
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            syncUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
        }
      }

      val (displayName, _) = queryUriMetadata(syncUri)

      // 1. Pull & merge remote changes if file already has content
      var mergedAnnotations = 0
      var mergedBookmarks = 0
      var remotePayload: LumenBackupPayload? = null
      val existingRaw = runCatching {
        context.contentResolver.openInputStream(syncUri)?.use { input ->
          input.bufferedReader(Charsets.UTF_8).readText()
        }
      }.getOrNull()?.trim()

      if (!existingRaw.isNullOrEmpty()) {
        // Never swallow JSON decode failures on non-empty sync files — aborting protects cloud data!
        val decoded = BackupSerializer.decode(existingRaw)
        remotePayload = decoded
        val restored = BackupSerializer.restoreIntoDatabase(db, decoded)
        mergedAnnotations = restored.annotationsRestored
        mergedBookmarks = restored.bookmarksRestored
      }

      // 2. Push freshly merged state back to Google Drive / SAF file, preserving unmatched remote docs
      val localBuilt = BackupSerializer.buildPayload(
        collections = db.getAllCollections(),
        documents = db.getAllDocuments(),
        strokes = db.getAllStrokes(),
        notes = db.getAllNotes(),
        bookmarks = db.getAllBookmarks(),
        readingDays = db.getAllReadingDays(),
        deletedIds = db.getAllTombstones(),
      )
      val mergedPayload = if (remotePayload != null) {
        BackupSerializer.preserveUnmatchedRemoteData(localBuilt, remotePayload)
      } else {
        localBuilt
      }
      val encoded = BackupSerializer.encode(mergedPayload)

      val wroteBack = runCatching {
        val stream = runCatching { context.contentResolver.openOutputStream(syncUri, "wt") }.getOrNull()
          ?: context.contentResolver.openOutputStream(syncUri, "w")
          ?: context.contentResolver.openOutputStream(syncUri)
        if (stream != null) {
          stream.use { out -> out.write(encoded.toByteArray(Charsets.UTF_8)) }
          true
        } else {
          false
        }
      }.getOrDefault(false)

      refreshLibrary()
      DriveSyncOutcome(
        displayName = displayName.ifBlank { "lumen_sync.json" },
        annotationsMerged = mergedAnnotations,
        bookmarksMerged = mergedBookmarks,
        wroteBackToCloud = wroteBack,
      )
    }
  }

  // --- Wi-Fi Local Direct Sync & Handoff Helpers ---

  suspend fun findDocumentByTitle(title: String): PdfDocumentRecord? = withContext(Dispatchers.IO) {
    db.findDocumentByTitle(title.trim())
  }

  suspend fun buildCurrentBackupJson(): String = withContext(Dispatchers.IO) {
    val payload = BackupSerializer.buildPayload(
      collections = db.getAllCollections(),
      documents = db.getAllDocuments(),
      strokes = db.getAllStrokes(),
      notes = db.getAllNotes(),
      bookmarks = db.getAllBookmarks(),
      readingDays = db.getAllReadingDays(),
      deletedIds = db.getAllTombstones(),
    )
    BackupSerializer.encode(payload)
  }

  suspend fun applyRemoteBackupJson(rawJson: String): BackupRestoreResult = withContext(Dispatchers.IO) {
    val payload = BackupSerializer.decode(rawJson)
    val res = BackupSerializer.restoreIntoDatabase(db, payload)
    refreshLibrary()
    res
  }

  suspend fun readMarkdownText(document: PdfDocumentRecord): String = withContext(Dispatchers.IO) {
    document.localCopyPath?.let { path ->
      val f = File(path)
      if (f.exists() && f.canRead()) return@withContext f.readText(Charsets.UTF_8)
    }
    val uri = Uri.parse(document.sourceUri)
    context.contentResolver.openInputStream(uri)?.use { input ->
      input.bufferedReader(Charsets.UTF_8).readText()
    } ?: throw IllegalStateException("No se pudo abrir el archivo Markdown.")
  }

  suspend fun convertMarkdownToLibraryPdf(
    document: PdfDocumentRecord,
    rawMarkdown: String,
  ): Result<PdfDocumentRecord> = withContext(Dispatchers.IO) {
    runCatching {
      val newId = UUID.randomUUID().toString()
      val destPdf = File(localPdfDir, "$newId.pdf")
      val baseTitle = "${document.title} (PDF)"
      var finalTitle = baseTitle
      var suffix = 2
      while (db.findDocumentByTitle(finalTitle) != null) {
        finalTitle = "$baseTitle $suffix"
        suffix++
      }
      MarkdownPdfConverter.convertMarkdownToPdfFile(rawMarkdown, document.title, destPdf)
      val pageCount = inspectAndSaveThumbnail(newId, localFile = destPdf, uri = null).coerceAtLeast(1)
      val now = System.currentTimeMillis()
      val record = PdfDocumentRecord(
        id = newId,
        title = finalTitle,
        sourceUri = Uri.fromFile(destPdf).toString(),
        localCopyPath = destPdf.absolutePath,
        format = "PDF",
        collectionId = document.collectionId,
        pageCount = pageCount,
        currentPage = 0,
        fileSizeBytes = destPdf.length(),
        isFavorite = false,
        addedAt = now,
        lastOpenedAt = now,
      )
      db.insertDocument(record)
      refreshLibrary()
      record
    }
  }

  fun allocateManagedPdfFile(prefix: String, isMarkdown: Boolean = false): File {
    val safe = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "wifi" }
    val ext = if (isMarkdown) ".md" else ".pdf"
    return File(localPdfDir, "${safe}_${UUID.randomUUID().toString().take(8)}$ext")
  }

  suspend fun importDownloadedLocalPdf(
    localFile: File,
    title: String,
    initialPage: Int = 0,
    format: String = "PDF",
  ): Result<PdfDocumentRecord> = withContext(Dispatchers.IO) {
    runCatching {
      val isMd = format.equals("MARKDOWN", ignoreCase = true) || MarkdownEngine.isMarkdownFileName(localFile.name) || MarkdownEngine.isMarkdownFileName(title)
      val cleanTitle = title
        .replace(Regex("""\.(pdf|md|markdown|mdown)$""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { "Documento Wi-Fi" }

      db.findDocumentByTitle(cleanTitle)?.let { existing ->
        localFile.delete()
        if (initialPage > 0 && initialPage != existing.currentPage && (existing.pageCount == 0 || initialPage < existing.pageCount)) {
          db.updateDocumentProgress(existing.id, initialPage, existing.pageCount, System.currentTimeMillis())
          refreshLibrary()
          return@runCatching db.getDocumentById(existing.id) ?: existing
        }
        return@runCatching existing
      }

      val id = UUID.randomUUID().toString()
      val ext = if (isMd) ".md" else ".pdf"
      val destFile = File(localPdfDir, "$id$ext")
      if (!localFile.renameTo(destFile)) {
        localFile.copyTo(destFile, overwrite = true)
        localFile.delete()
      }

      val resolvedCount: Int
      if (isMd) {
        val rawMd = destFile.readText(Charsets.UTF_8)
        resolvedCount = MarkdownEngine.parse(rawMd).virtualPageCount
        runCatching {
          MarkdownPdfConverter.saveMarkdownThumbnail(cleanTitle, rawMd, getThumbnailFile(id))
        }
      } else {
        val pageCount = inspectAndSaveThumbnail(id, localFile = destFile, uri = null)
        if (pageCount == 0) {
          destFile.delete()
          throw IllegalStateException("El archivo PDF transferido por Wi-Fi está dañado.")
        }
        resolvedCount = pageCount.coerceAtLeast(0)
      }

      val safePage = if (resolvedCount > 0) initialPage.coerceIn(0, resolvedCount - 1) else 0
      val now = System.currentTimeMillis()
      val record = PdfDocumentRecord(
        id = id,
        title = cleanTitle,
        sourceUri = Uri.fromFile(destFile).toString(),
        localCopyPath = destFile.absolutePath,
        format = if (isMd) "MARKDOWN" else "PDF",
        collectionId = null,
        pageCount = resolvedCount,
        currentPage = safePage,
        fileSizeBytes = destFile.length(),
        isFavorite = false,
        addedAt = now,
        lastOpenedAt = now,
      )
      db.insertDocument(record)
      refreshLibrary()
      record
    }
  }

  fun openDocumentInputStreamBlocking(document: PdfDocumentRecord): InputStream? {
    return runCatching {
      document.localCopyPath?.let { path ->
        val f = File(path)
        if (f.exists() && f.canRead()) return@runCatching FileInputStream(f)
      }
      val uri = Uri.parse(document.sourceUri)
      context.contentResolver.openInputStream(uri)
    }.getOrNull()
  }

  fun getDocumentExactLengthBlocking(document: PdfDocumentRecord): Long {
    document.localCopyPath?.let { path ->
      val f = File(path)
      if (f.exists() && f.length() > 0L) return f.length()
    }
    return runCatching {
      val uri = Uri.parse(document.sourceUri)
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
        afd.length.takeIf { it > 0L }
      }
    }.getOrNull() ?: 0L
  }

  suspend fun uploadDocumentToWifiPeer(
    host: String,
    port: Int,
    pin: String,
    document: PdfDocumentRecord,
    openOnPc: Boolean = false,
    pageIndex: Int = 0,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val length = getDocumentExactLengthBlocking(document)
    WifiSyncClient.uploadPdfStream(
      host = host,
      port = port,
      pin = pin,
      title = document.title,
      knownLength = length,
      openStream = { openDocumentInputStreamBlocking(document) },
      format = if (document.isMarkdown) "MARKDOWN" else "PDF",
      openOnPc = openOnPc,
      pageIndex = pageIndex,
    )
  }

  suspend fun getFolderDisplayName(treeUri: Uri): String = withContext(Dispatchers.IO) {
    runCatching { DocumentFile.fromTreeUri(context, treeUri)?.name }.getOrNull()
      ?.takeIf { it.isNotBlank() } ?: "Carpeta PDFs"
  }
}
