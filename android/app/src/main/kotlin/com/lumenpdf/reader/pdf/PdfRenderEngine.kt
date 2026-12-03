package com.lumenpdf.reader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.lumenpdf.reader.model.ContentCropInsets
import com.lumenpdf.reader.model.PageDimension
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PdfPasswordRequiredException(message: String) : IllegalStateException(message)

/**
 * Thread-safe, memory-bounded PDF rendering engine backed by Android's native PdfRenderer,
 * with automatic PDFBox decryption support for password-protected PDFs across Android 6–16.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PdfRenderEngine private constructor(
  private val pfd: ParcelFileDescriptor,
  private val renderer: PdfRenderer,
  private val tempDecryptedFile: File? = null,
) : Closeable {

  private val renderDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
  private val mutex = Mutex()

  @Volatile
  private var closed = false

  val pageCount: Int = renderer.pageCount

  private val pageDimensionCache = ConcurrentHashMap<Int, PageDimension>()

  /**
   * Returns a [PdfDocumentRecord] pointing to the decrypted temp file when this PDF was unlocked
   * with a password, allowing TOC, Search, TTS, and Annotated PDF Export to work seamlessly!
   */
  fun effectiveDocument(original: PdfDocumentRecord): PdfDocumentRecord {
    val dec = tempDecryptedFile
    return if (dec != null && dec.exists()) {
      original.copy(localCopyPath = dec.absolutePath)
    } else {
      original
    }
  }

  private val isLowMemoryHeap: Boolean = (Runtime.getRuntime().maxMemory() / (1024L * 1024L)) < 260L

  // Adaptive bitmap cache so 2GB RAM phones and 8GB RAM tablets both run smoothly without OOM.
  private val cacheMaxKb: Int = if (isLowMemoryHeap) {
    ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).coerceIn(10_000L, 28_000L).toInt()
  } else {
    ((Runtime.getRuntime().maxMemory() / 1024L) / 7L).coerceIn(18_000L, 84_000L).toInt()
  }

  private val maxAllowedPageWidthPx: Int = if (isLowMemoryHeap) 1520 else 2200

  private val pageCache = object : LruCache<String, Bitmap>(cacheMaxKb) {
    override fun sizeOf(key: String, bitmap: Bitmap): Int {
      return (bitmap.allocationByteCount / 1024).coerceAtLeast(1)
    }
  }

  private val thumbCache = object : LruCache<Int, Bitmap>(12_000) {
    override fun sizeOf(key: Int, bitmap: Bitmap): Int {
      return (bitmap.allocationByteCount / 1024).coerceAtLeast(1)
    }
  }

  suspend fun getPageDimension(pageIndex: Int): PageDimension {
    pageDimensionCache[pageIndex]?.let { return it }
    if (closed || pageIndex !in 0 until pageCount) return PageDimension(595, 842)
    return withContext(renderDispatcher) {
      mutex.withLock {
        if (closed) return@withLock PageDimension(595, 842)
        pageDimensionCache[pageIndex]?.let { return@withLock it }
        renderer.openPage(pageIndex).use { page ->
          PageDimension(page.width, page.height).also { pageDimensionCache[pageIndex] = it }
        }
      }
    }
  }

  suspend fun preloadInitialDimensions(limit: Int = 40): Map<Int, PageDimension> {
    if (closed) return emptyMap()
    return withContext(renderDispatcher) {
      mutex.withLock {
        if (closed) return@withLock emptyMap()
        val count = minOf(pageCount, limit)
        for (i in 0 until count) {
          if (!pageDimensionCache.containsKey(i)) {
            renderer.openPage(i).use { page ->
              pageDimensionCache[i] = PageDimension(page.width, page.height)
            }
          }
        }
        HashMap(pageDimensionCache)
      }
    }
  }

  fun getCachedPageBitmap(pageIndex: Int, bucketWidthPx: Int, rotationDegrees: Int = 0): Bitmap? {
    val bmp = pageCache.get(cacheKey(pageIndex, bucketWidthPx, rotationDegrees))
    return if (bmp != null && !bmp.isRecycled) bmp else null
  }

  suspend fun renderPage(pageIndex: Int, targetWidthPx: Int, rotationDegrees: Int = 0): Bitmap? {
    if (closed || pageIndex !in 0 until pageCount) return null
    val rot = AnnotationGeometry.normalizeRotationDegrees(rotationDegrees)
    val bucketWidth = bucketizeWidth(targetWidthPx)
    val key = cacheKey(pageIndex, bucketWidth, rot)
    pageCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

    return withContext(renderDispatcher) {
      mutex.withLock {
        if (closed) return@withLock null
        pageCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withLock it }

        renderer.openPage(pageIndex).use { page ->
          pageDimensionCache[pageIndex] = PageDimension(page.width, page.height)
          val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
          val clampedWidth = bucketWidth.coerceIn(360, maxAllowedPageWidthPx)
          val computedHeight = (clampedWidth * aspect).toInt().coerceIn(360, if (isLowMemoryHeap) 2200 else 3200)

          val baseBitmap = try {
            Bitmap.createBitmap(clampedWidth, computedHeight, Bitmap.Config.ARGB_8888)
          } catch (_: OutOfMemoryError) {
            // Gracefully evict cache and retry at safe half-width on very low-RAM phones
            pageCache.evictAll()
            val fallbackW = (clampedWidth / 2).coerceAtLeast(360)
            val fallbackH = (fallbackW * aspect).toInt().coerceIn(360, 1400)
            Bitmap.createBitmap(fallbackW, fallbackH, Bitmap.Config.RGB_565)
          }
          Canvas(baseBitmap).drawColor(Color.WHITE)
          page.render(baseBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

          val finalBitmap = if (rot == 0) {
            baseBitmap
          } else {
            val matrix = Matrix().apply { postRotate(rot.toFloat()) }
            val rotated = try {
              Bitmap.createBitmap(baseBitmap, 0, 0, baseBitmap.width, baseBitmap.height, matrix, true)
            } catch (_: OutOfMemoryError) {
              pageCache.evictAll()
              baseBitmap
            }
            if (rotated !== baseBitmap) {
              baseBitmap.recycle()
            }
            rotated
          }
          pageCache.put(key, finalBitmap)
          finalBitmap
        }
      }
    }
  }

  suspend fun renderThumbnail(pageIndex: Int, maxWidthPx: Int = 220): Bitmap? {
    if (closed || pageIndex !in 0 until pageCount) return null
    thumbCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return it }

    return withContext(renderDispatcher) {
      mutex.withLock {
        if (closed) return@withLock null
        thumbCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return@withLock it }

        renderer.openPage(pageIndex).use { page ->
          val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
          val width = maxWidthPx.coerceIn(120, 320)
          val height = (width * aspect).toInt().coerceIn(120, 480)
          val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
          Canvas(bitmap).drawColor(Color.WHITE)
          page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
          thumbCache.put(pageIndex, bitmap)
          bitmap
        }
      }
    }
  }

  suspend fun detectDocumentCropInsets(): ContentCropInsets {
    if (closed || pageCount <= 0) return ContentCropInsets()
    val samplePages = listOf(0, pageCount / 3, pageCount / 2)
      .distinct()
      .filter { it in 0 until pageCount }
    var minHorizontal = 0.22f
    var anyMeasured = false
    for (p in samplePages) {
      val thumb = renderThumbnail(p, maxWidthPx = 220) ?: continue
      val insets = MarginCropDetector.detectFromBitmap(thumb)
      if (insets.hasSignificantMargins) {
        anyMeasured = true
        minHorizontal = minOf(minHorizontal, insets.leftFraction, insets.rightFraction)
      } else {
        // If any sampled page has full-bleed content, stay conservative
        minHorizontal = minOf(minHorizontal, insets.leftFraction, insets.rightFraction)
      }
    }
    return if (anyMeasured && minHorizontal >= 0.03f) {
      ContentCropInsets(leftFraction = minHorizontal, rightFraction = minHorizontal)
    } else {
      // Gentle default zoom-crop fallback (1.12x) if margins are modest
      ContentCropInsets(leftFraction = 0.055f, rightFraction = 0.055f)
    }
  }

  @Synchronized
  override fun close() {
    if (closed) return
    closed = true
    pageCache.evictAll()
    thumbCache.evictAll()
    runCatching { renderer.close() }
    runCatching { pfd.close() }
    runCatching { tempDecryptedFile?.delete() }
  }

  private fun bucketizeWidth(widthPx: Int): Int {
    // Round to 160px buckets to maximize LRU cache hits across minor resize/zoom fluctuations
    val clamped = widthPx.coerceIn(480, 2200)
    return ((clamped + 159) / 160) * 160
  }

  private fun cacheKey(pageIndex: Int, bucketWidth: Int, rotationDegrees: Int = 0): String =
    "${pageIndex}@${bucketWidth}@r${rotationDegrees}"

  companion object {
    fun openDocument(
      context: Context,
      document: PdfDocumentRecord,
      password: String? = null,
    ): Result<PdfRenderEngine> {
      return runCatching {
        if (!password.isNullOrEmpty()) {
          return@runCatching openDecryptedWithPdfBox(context, document, password)
        }
        val pfd = openParcelFileDescriptor(context, document)
          ?: throw IllegalStateException("No se pudo abrir el archivo PDF. Puede haberse movido o borrado.")
        try {
          val renderer = PdfRenderer(pfd)
          PdfRenderEngine(pfd, renderer)
        } catch (_: SecurityException) {
          runCatching { pfd.close() }
          throw PdfPasswordRequiredException("Este PDF está protegido con contraseña.")
        } catch (t: Throwable) {
          runCatching { pfd.close() }
          throw t
        }
      }
    }

    private fun openDecryptedWithPdfBox(
      context: Context,
      document: PdfDocumentRecord,
      password: String,
    ): PdfRenderEngine {
      runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
      val stream: InputStream = openInputStream(context, document)
        ?: throw IllegalStateException("No se pudo leer el archivo PDF protegido.")
      val unlockedDir = File(context.cacheDir, "unlocked").apply { mkdirs() }
      val outFile = File(unlockedDir, "${document.id}_${System.currentTimeMillis()}.pdf")
      try {
        stream.use { input ->
          val pdDoc = try {
            PDDocument.load(input, password, MemoryUsageSetting.setupTempFileOnly())
          } catch (_: Throwable) {
            throw PdfPasswordRequiredException("Contraseña incorrecta. Probá nuevamente.")
          }
          pdDoc.use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(outFile)
          }
        }
        val pfd = ParcelFileDescriptor.open(outFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
          val renderer = PdfRenderer(pfd)
          PdfRenderEngine(pfd, renderer, tempDecryptedFile = outFile)
        } catch (t: Throwable) {
          runCatching { pfd.close() }
          runCatching { outFile.delete() }
          throw t
        }
      } catch (t: Throwable) {
        runCatching { outFile.delete() }
        throw t
      }
    }

    private fun openInputStream(context: Context, document: PdfDocumentRecord): InputStream? {
      document.localCopyPath?.let { path ->
        val file = File(path)
        if (file.exists() && file.canRead()) return FileInputStream(file)
      }
      val uri = Uri.parse(document.sourceUri)
      return when (uri.scheme) {
        "file" -> uri.path?.let { p -> File(p).takeIf { it.exists() }?.let { FileInputStream(it) } }
        else -> context.contentResolver.openInputStream(uri)
      }
    }

    fun openParcelFileDescriptor(context: Context, document: PdfDocumentRecord): ParcelFileDescriptor? {
      document.localCopyPath?.let { path ->
        val file = File(path)
        if (file.exists() && file.canRead()) {
          return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
      }
      val uri = Uri.parse(document.sourceUri)
      return when (uri.scheme) {
        "file" -> uri.path?.let { path ->
          val file = File(path)
          if (file.exists()) ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) else null
        }
        else -> context.contentResolver.openFileDescriptor(uri, "r")
      }
    }
  }
}
