package com.lumenpdf.reader.pdf

import android.content.Context
import android.net.Uri
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.SearchResultItem
import com.lumenpdf.reader.model.TocItem
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Lazy, low-RAM PDFBox helper used strictly for text search, Table of Contents (Outline),
 * and page text extraction for offline Text-to-Speech.
 * Rendering stays on Android's ultra-fast native PdfRenderer.
 */
class PdfTextAndTocEngine(
  private val context: Context,
  private val documentRecord: PdfDocumentRecord,
) : Closeable {

  private val mutex = Mutex()
  private val docCloseLock = Any()
  private var pdDocument: PDDocument? = null
  private val pageTextCache = LinkedHashMap<Int, String>(24, 0.75f, true)

  @Volatile
  private var closed = false

  private fun ensureInitializedLocked(): PDDocument? {
    if (closed) return null
    pdDocument?.let { return it }

    if (pdfBoxInitialized.compareAndSet(false, true)) {
      runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    val memSetting = MemoryUsageSetting.setupTempFileOnly()
    val loaded = runCatching {
      val localFile = documentRecord.localCopyPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() }
      if (localFile != null) {
        PDDocument.load(localFile, memSetting)
      } else {
        val uri = Uri.parse(documentRecord.sourceUri)
        val stream: InputStream = when (uri.scheme) {
          "file" -> File(requireNotNull(uri.path)).inputStream()
          else -> context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir stream del PDF")
        }
        stream.use { PDDocument.load(it, memSetting) }
      }
    }.getOrNull()

    pdDocument = loaded
    return loaded
  }

  suspend fun extractTableOfContents(): List<TocItem> = withContext(Dispatchers.IO) {
    mutex.withLock {
      val doc = ensureInitializedLocked() ?: return@withLock emptyList()
      val outline = doc.documentCatalog?.documentOutline ?: return@withLock emptyList()
      val items = mutableListOf<TocItem>()
      collectOutlineNodes(doc, outline.firstChild, depth = 0, out = items, maxItems = 400)
      items
    }
  }

  private fun collectOutlineNodes(
    doc: PDDocument,
    first: PDOutlineItem?,
    depth: Int,
    out: MutableList<TocItem>,
    maxItems: Int,
  ) {
    var current = first
    while (current != null && out.size < maxItems) {
      val title = current.title?.trim().orEmpty()
      if (title.isNotEmpty()) {
        val pageIdx = runCatching {
          val destPage = current.findDestinationPage(doc)
          if (destPage != null) doc.pages.indexOf(destPage) else -1
        }.getOrDefault(-1)
        if (pageIdx >= 0) {
          out.add(TocItem(title = title, pageIndex = pageIdx, depth = depth.coerceAtMost(3)))
        }
      }
      if (depth < 3 && current.firstChild != null) {
        collectOutlineNodes(doc, current.firstChild, depth + 1, out, maxItems)
      }
      current = current.nextSibling
    }
  }

  suspend fun extractPageText(pageIndex: Int): String = withContext(Dispatchers.IO) {
    mutex.withLock {
      pageTextCache[pageIndex]?.let { return@withLock it }
      val doc = ensureInitializedLocked() ?: return@withLock ""
      if (pageIndex !in 0 until doc.numberOfPages) return@withLock ""
      val text = runCatching {
        val stripper = PDFTextStripper().apply {
          startPage = pageIndex + 1
          endPage = pageIndex + 1
          sortByPosition = true
        }
        stripper.getText(doc)
          .replace(Regex("[\\t\\x0B\\f\\r]+"), " ")
          .replace(Regex(" {2,}"), " ")
          .trim()
      }.getOrDefault("")
      if (pageTextCache.size > 30) {
        pageTextCache.keys.firstOrNull()?.let { pageTextCache.remove(it) }
      }
      pageTextCache[pageIndex] = text
      text
    }
  }

  suspend fun search(
    query: String,
    onProgress: (Float) -> Unit = {},
  ): List<SearchResultItem> = withContext(Dispatchers.IO) {
    val needle = query.trim()
    if (needle.length < 2) return@withContext emptyList()

    val pageCount = mutex.withLock {
      ensureInitializedLocked()?.numberOfPages ?: 0
    }
    if (pageCount <= 0) return@withContext emptyList()

    val results = mutableListOf<SearchResultItem>()
    val stripper = PDFTextStripper().apply { sortByPosition = true }

    for (pageIdx in 0 until pageCount) {
      currentCoroutineContext().ensureActive()
      val text = mutex.withLock {
        if (closed) return@withLock ""
        pageTextCache[pageIdx] ?: run {
          synchronized(docCloseLock) {
            val doc = pdDocument ?: return@synchronized ""
            if (closed) return@synchronized ""
            runCatching {
              stripper.startPage = pageIdx + 1
              stripper.endPage = pageIdx + 1
              stripper.getText(doc)
            }.getOrDefault("")
          }.also { extracted ->
            if (extracted.isNotEmpty() && pageTextCache.size < 40) pageTextCache[pageIdx] = extracted
          }
        }
      }

      if (text.isNotEmpty()) {
        val normalized = text.replace(Regex("\\s+"), " ")
        val firstMatchIdx = normalized.indexOf(needle, ignoreCase = true)
        if (firstMatchIdx >= 0) {
          var count = 0
          var searchFrom = 0
          while (true) {
            val found = normalized.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
            if (found < 0) break
            count++
            searchFrom = found + needle.length
          }
          val start = (firstMatchIdx - 42).coerceAtLeast(0)
          val end = (firstMatchIdx + needle.length + 72).coerceAtMost(normalized.length)
          val prefix = if (start > 0) "…" else ""
          val suffix = if (end < normalized.length) "…" else ""
          val snippet = "$prefix${normalized.substring(start, end).trim()}$suffix"
          results.add(
            SearchResultItem(
              pageIndex = pageIdx,
              snippet = snippet,
              matchCount = count,
            ),
          )
        }
      }
      if (pageIdx % 4 == 0 || pageIdx == pageCount - 1) {
        onProgress((pageIdx + 1).toFloat() / pageCount.toFloat())
      }
    }
    results
  }

  override fun close() {
    closed = true
    synchronized(docCloseLock) {
      val doc = pdDocument
      pdDocument = null
      runCatching { doc?.close() }
    }
    runCatching { pageTextCache.clear() }
  }

  companion object {
    private val pdfBoxInitialized = AtomicBoolean(false)
  }
}
