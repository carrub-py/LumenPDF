package com.lumenpdf.reader.anki

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.nio.charset.StandardCharsets

/**
 * Zero-dependency Protobuf wire decoders for modern Anki 23.10+ (`collection.anki21b` & `media`)
 * plus streaming Zstandard detection (`0x28 0xB5 0x2F 0xFD`) so huge archives never bloat RAM.
 */
object AnkiProtobuf {

  private const val ZSTD_0: Byte = 0x28
  private const val ZSTD_1: Byte = 0xB5.toByte()
  private const val ZSTD_2: Byte = 0x2F
  private const val ZSTD_3: Byte = 0xFD.toByte()

  fun isZstdMagic(bytes: ByteArray, length: Int = bytes.size): Boolean {
    return length >= 4 &&
      bytes[0] == ZSTD_0 &&
      bytes[1] == ZSTD_1 &&
      bytes[2] == ZSTD_2 &&
      bytes[3] == ZSTD_3
  }

  /**
   * Copies an [InputStream] straight to [destFile] in 64 KB streaming chunks.
   * Automatically peeks the first 4 bytes: if they match Zstandard magic (`28 B5 2F FD`),
   * streams through `ZstdInputStream` directly to disk without buffering the full payload in RAM!
   */
  fun streamCopyAutoDecompressZstd(
    input: InputStream,
    destFile: File,
    zstdWrap: (InputStream) -> InputStream,
  ) {
    // Shield the underlying stream (e.g. ZipInputStream) so closing ZstdInputStream after an entry
    // releases native ZSTD_DStream memory without closing the whole archive stream!
    val nonClosing = object : FilterInputStream(input) {
      override fun close() {
        // Intentionally no-op: caller owns underlying stream lifecycle
      }
    }
    val pb = PushbackInputStream(nonClosing, 4)
    val header = ByteArray(4)
    var readTotal = 0
    while (readTotal < 4) {
      val r = pb.read(header, readTotal, 4 - readTotal)
      if (r <= 0) break
      readTotal += r
    }
    if (readTotal > 0) {
      pb.unread(header, 0, readTotal)
    }

    val isZstd = isZstdMagic(header, readTotal)
    val buffer = ByteArray(64 * 1024)
    if (isZstd) {
      zstdWrap(pb).use { source ->
        FileOutputStream(destFile).use { out ->
          while (true) {
            val n = source.read(buffer)
            if (n <= 0) break
            out.write(buffer, 0, n)
          }
        }
      }
    } else {
      FileOutputStream(destFile).use { out ->
        while (true) {
          val n = pb.read(buffer)
          if (n <= 0) break
          out.write(buffer, 0, n)
        }
      }
    }
  }

  fun decompressBytesIfZstd(
    raw: ByteArray,
    zstdWrap: ((InputStream) -> InputStream)? = null,
  ): ByteArray {
    if (!isZstdMagic(raw) || zstdWrap == null) return raw
    val out = ByteArrayOutputStream(raw.size * 2)
    zstdWrap(ByteArrayInputStream(raw)).use { zin ->
      val buf = ByteArray(16 * 1024)
      while (true) {
        val n = zin.read(buf)
        if (n <= 0) break
        out.write(buf, 0, n)
      }
    }
    return out.toByteArray()
  }

  private class WireReader(
    val buf: ByteArray,
    var pos: Int = 0,
    val end: Int = buf.size,
  ) {
    fun readVarint(): Long {
      var result = 0L
      var shift = 0
      while (pos < end && shift < 64) {
        val b = buf[pos++].toInt() and 0xFF
        result = result or ((b.toLong() and 0x7FL) shl shift)
        if ((b and 0x80) == 0) return result
        shift += 7
      }
      return result
    }

    fun readBytes(len: Int): ByteArray {
      val safe = len.coerceIn(0, (end - pos).coerceAtLeast(0))
      val out = buf.copyOfRange(pos, pos + safe)
      pos += safe
      return out
    }

    fun readUtf8(len: Int): String {
      val safe = len.coerceIn(0, (end - pos).coerceAtLeast(0))
      val str = String(buf, pos, safe, StandardCharsets.UTF_8)
      pos += safe
      return str
    }

    fun skipField(wireType: Int) {
      when (wireType) {
        0 -> readVarint()
        1 -> pos = (pos + 8).coerceAtMost(end)
        2 -> {
          val len = readVarint().toInt().coerceAtLeast(0)
          pos = (pos + len).coerceAtMost(end)
        }
        5 -> pos = (pos + 4).coerceAtMost(end)
        else -> pos = end
      }
    }
  }

  data class NotetypeConfig(val kind: Int, val css: String)
  data class TemplateConfig(val qfmt: String, val afmt: String)

  /**
   * Decodes `notetypes.config` (`anki.notetypes.Notetype.Config`):
   *   field 1 (varint): kind (0 = NORMAL, 1 = CLOZE)
   *   field 3 (string): css
   */
  fun parseNotetypeConfig(blob: ByteArray?): NotetypeConfig {
    if (blob == null || blob.isEmpty()) return NotetypeConfig(0, "")
    val r = WireReader(blob)
    var kind = 0
    var css = ""
    while (r.pos < r.end) {
      val tag = r.readVarint()
      if (tag == 0L) break
      val fieldNum = (tag ushr 3).toInt()
      val wireType = (tag and 0x07L).toInt()
      when {
        fieldNum == 1 && wireType == 0 -> kind = r.readVarint().toInt()
        fieldNum == 3 && wireType == 2 -> css = r.readUtf8(r.readVarint().toInt())
        else -> r.skipField(wireType)
      }
    }
    return NotetypeConfig(kind, css)
  }

  /**
   * Decodes `templates.config` (`anki.notetypes.Notetype.Template.Config`):
   *   field 1 (string): q_format
   *   field 2 (string): a_format
   */
  fun parseTemplateConfig(blob: ByteArray?): TemplateConfig {
    if (blob == null || blob.isEmpty()) return TemplateConfig("", "")
    val r = WireReader(blob)
    var qfmt = ""
    var afmt = ""
    while (r.pos < r.end) {
      val tag = r.readVarint()
      if (tag == 0L) break
      val fieldNum = (tag ushr 3).toInt()
      val wireType = (tag and 0x07L).toInt()
      when {
        fieldNum == 1 && wireType == 2 -> qfmt = r.readUtf8(r.readVarint().toInt())
        fieldNum == 2 && wireType == 2 -> afmt = r.readUtf8(r.readVarint().toInt())
        else -> r.skipField(wireType)
      }
    }
    return TemplateConfig(qfmt, afmt)
  }

  /**
   * Decodes Anki `media` manifest supporting BOTH legacy JSON and modern Anki 23.10+
   * Zstd-compressed Protobuf `MediaEntries`. Returns map of zip entry name -> original filename.
   */
  fun parseMediaManifest(
    raw: ByteArray,
    zstdWrap: ((InputStream) -> InputStream)? = null,
  ): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    val data = decompressBytesIfZstd(raw, zstdWrap)
    if (data.isEmpty()) return emptyMap()

    // Skip whitespace & optional UTF-8 BOM
    var idx = 0
    if (data.size >= 3 &&
      data[0] == 0xEF.toByte() &&
      data[1] == 0xBB.toByte() &&
      data[2] == 0xBF.toByte()
    ) {
      idx = 3
    }
    while (idx < data.size && (data[idx] == 0x20.toByte() || data[idx] == 0x09.toByte() || data[idx] == 0x0A.toByte() || data[idx] == 0x0D.toByte())) {
      idx++
    }

    if (idx < data.size && data[idx] == '{'.code.toByte()) {
      runCatching {
        val text = String(data, idx, data.size - idx, StandardCharsets.UTF_8)
        val obj = JSONObject(text)
        val result = LinkedHashMap<String, String>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          val v = obj.optString(k, "").trim()
          if (v.isNotEmpty()) result[k] = v
        }
        return result
      }
    }

    // Protobuf MediaEntries { repeated MediaEntry entries = 1; }
    val out = LinkedHashMap<String, String>()
    val outer = WireReader(data)
    var entryIndex = 0
    while (outer.pos < outer.end) {
      val tag = outer.readVarint()
      if (tag == 0L) break
      val fieldNum = (tag ushr 3).toInt()
      val wireType = (tag and 0x07L).toInt()
      if (fieldNum == 1 && wireType == 2) {
        val len = outer.readVarint().toInt()
        val entryBytes = outer.readBytes(len)
        val inner = WireReader(entryBytes)
        var name = ""
        var legacyIdx: Int? = null
        while (inner.pos < inner.end) {
          val eTag = inner.readVarint()
          if (eTag == 0L) break
          val eField = (eTag ushr 3).toInt()
          val eWire = (eTag and 0x07L).toInt()
          when {
            eField == 1 && eWire == 2 -> name = inner.readUtf8(inner.readVarint().toInt())
            eField == 255 && eWire == 0 -> legacyIdx = inner.readVarint().toInt()
            else -> inner.skipField(eWire)
          }
        }
        if (name.isNotEmpty()) {
          val key = (legacyIdx ?: entryIndex).toString()
          out[key] = name
        }
        entryIndex++
      } else {
        outer.skipField(wireType)
      }
    }
    return out
  }
}
