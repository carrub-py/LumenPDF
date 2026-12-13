package com.lumenpdf.reader.data

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class WifiPeerInfo(
  val deviceName: String,
  val ip: String,
  val port: Int,
  val version: String = "",
  val activeDocTitle: String? = null,
  val activeDocPage: Int = 0,
  val docCount: Int = 0,
)

data class WifiRemoteDoc(
  val id: String,
  val title: String,
  val format: String = "PDF",
  val pageCount: Int,
  val currentPage: Int,
  val fileSizeBytes: Long,
)

data class WifiSyncExchangeResult(
  val mergedBackupJson: String,
  val activeDocTitle: String?,
  val activeDocPage: Int,
  val remoteDocuments: List<WifiRemoteDoc>,
)

@Serializable
private data class HandoffRequestPayload(
  val title: String,
  val pageIndex: Int,
)

object WifiSyncClient {
  const val UDP_DISCOVERY_PORT = 47832
  const val DEFAULT_HTTP_PORT = 47833

  private val json = Json { ignoreUnknownKeys = true }

  /**
   * Sends a UDP LAN discovery probe and listens for LumenPDF PC beacons on the same Wi-Fi network.
   */
  suspend fun discoverPeers(timeoutMs: Long = 2400L): List<WifiPeerInfo> = withContext(Dispatchers.IO) {
    val found = linkedMapOf<String, WifiPeerInfo>()
    var socket: DatagramSocket? = null
    try {
      socket = DatagramSocket().apply {
        broadcast = true
        soTimeout = 400
      }
      val probe = "LUMEN_DISCOVER".toByteArray(Charsets.UTF_8)
      runCatching {
        val pkt = DatagramPacket(probe, probe.size, InetAddress.getByName("255.255.255.255"), UDP_DISCOVERY_PORT)
        socket.send(pkt)
      }

      val deadline = System.currentTimeMillis() + timeoutMs
      val buf = ByteArray(4096)
      while (System.currentTimeMillis() < deadline) {
        val resp = DatagramPacket(buf, buf.size)
        try {
          socket.receive(resp)
          val text = String(resp.data, 0, resp.length, Charsets.UTF_8).trim()
          parsePeerPacket(text, resp.address?.hostAddress)?.let { peer ->
            found["${peer.ip}:${peer.port}"] = peer
          }
        } catch (_: SocketTimeoutException) {
          // Resend probe once halfway through for reliability on sleepy Wi-Fi radios
          if (found.isEmpty() && System.currentTimeMillis() + 900L < deadline) {
            runCatching {
              val pkt = DatagramPacket(probe, probe.size, InetAddress.getByName("255.255.255.255"), UDP_DISCOVERY_PORT)
              socket.send(pkt)
            }
          }
        }
      }
    } catch (_: Throwable) {
      // Non-fatal: user can still connect via manual IP
    } finally {
      runCatching { socket?.close() }
    }
    found.values.toList()
  }

  internal fun parsePeerPacket(rawJson: String, fallbackIp: String?): WifiPeerInfo? {
    return runCatching {
      val obj = json.parseToJsonElement(rawJson).jsonObject
      if (obj["app"]?.jsonPrimitive?.content != "LumenPDF") return null
      val ip = obj["ip"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: fallbackIp ?: return null
      val port = obj["port"]?.jsonPrimitive?.intOrNull ?: DEFAULT_HTTP_PORT
      val deviceName = obj["deviceName"]?.jsonPrimitive?.content ?: "LumenPDF PC"
      val version = obj["version"]?.jsonPrimitive?.content ?: ""
      val activeTitle = obj["activeDocTitle"]?.jsonPrimitive?.content?.takeIf { it != "null" && it.isNotBlank() }
      val activePage = obj["activeDocPage"]?.jsonPrimitive?.intOrNull ?: 0
      val docCount = obj["docCount"]?.jsonPrimitive?.intOrNull ?: 0
      WifiPeerInfo(
        deviceName = deviceName,
        ip = ip,
        port = port,
        version = version,
        activeDocTitle = activeTitle,
        activeDocPage = activePage,
        docCount = docCount,
      )
    }.getOrNull()
  }

  suspend fun pingHost(host: String, port: Int = DEFAULT_HTTP_PORT): Result<WifiPeerInfo> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        val conn = openConnection("http://$cleanHost:$port/api/ping", "GET", pin = null, timeoutMs = 4500)
        try {
          val code = conn.responseCode
          val body = readStreamText(conn, code)
          if (code !in 200..299) {
            throw IllegalStateException("La PC respondió con error ($code).")
          }
          val obj = json.parseToJsonElement(body).jsonObject
          if (obj["app"]?.jsonPrimitive?.content != "LumenPDF") {
            throw IllegalStateException("El equipo en $cleanHost no es LumenPDF PC.")
          }
          WifiPeerInfo(
            deviceName = obj["deviceName"]?.jsonPrimitive?.content ?: cleanHost,
            ip = cleanHost,
            port = port,
            version = obj["version"]?.jsonPrimitive?.content ?: "",
            activeDocTitle = obj["activeDocTitle"]?.jsonPrimitive?.content?.takeIf { it != "null" && it.isNotBlank() },
            activeDocPage = obj["activeDocPage"]?.jsonPrimitive?.intOrNull ?: 0,
            docCount = obj["docCount"]?.jsonPrimitive?.intOrNull ?: 0,
          )
        } finally {
          conn.disconnect()
        }
      }
    }

  suspend fun syncBidirectionally(
    host: String,
    port: Int,
    pin: String,
    localBackupJson: String,
  ): Result<WifiSyncExchangeResult> = withContext(Dispatchers.IO) {
    runCatching {
      val conn = openConnection("http://$host:$port/api/sync", "POST", pin = pin, timeoutMs = 15_000)
      try {
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(localBackupJson.toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val body = readStreamText(conn, code)
        if (code == 401) {
          throw IllegalStateException("PIN incorrecto. Revisá el código de 4 dígitos en LumenPDF PC.")
        }
        if (code == 429) {
          throw IllegalStateException("Demasiados intentos de PIN. Esperá un minuto e intentá de nuevo.")
        }
        if (code !in 200..299) {
          throw IllegalStateException(extractError(body) ?: "Error HTTP $code sincronizando por Wi-Fi.")
        }

        val root = json.parseToJsonElement(body).jsonObject
        val mergedObj = root["mergedBackup"]?.jsonObject
          ?: throw IllegalStateException("Respuesta de sincronización incompleta desde la PC.")
        val activeTitle = root["activeDocTitle"]?.jsonPrimitive?.content?.takeIf { it != "null" && it.isNotBlank() }
        val activePage = root["activeDocPage"]?.jsonPrimitive?.intOrNull ?: 0
        val docs = parseRemoteDocs(root)

        WifiSyncExchangeResult(
          mergedBackupJson = mergedObj.toString(),
          activeDocTitle = activeTitle,
          activeDocPage = activePage,
          remoteDocuments = docs,
        )
      } finally {
        conn.disconnect()
      }
    }
  }

  suspend fun downloadPdfToFile(
    host: String,
    port: Int,
    pin: String,
    title: String,
    destFile: File,
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val encodedTitle = URLEncoder.encode(title, "UTF-8")
      val conn = openConnection("http://$host:$port/api/pdf?title=$encodedTitle", "GET", pin = pin, timeoutMs = 120_000)
      try {
        val code = conn.responseCode
        if (code == 401) throw IllegalStateException("PIN incorrecto.")
        if (code == 429) throw IllegalStateException("Demasiados intentos de PIN. Esperá un minuto.")
        if (code !in 200..299) {
          throw IllegalStateException("No se pudo descargar \"$title\" desde la PC (HTTP $code).")
        }
        try {
          conn.inputStream.use { input ->
            FileOutputStream(destFile).use { out ->
              input.copyTo(out, bufferSize = 64 * 1024)
            }
          }
        } catch (err: Throwable) {
          runCatching { destFile.delete() }
          throw err
        }
        destFile
      } finally {
        conn.disconnect()
      }
    }
  }

  /**
   * Streams a PDF directly from disk / ContentResolver over HTTP in 64 KB chunks
   * without allocating the entire PDF in Android heap memory (zero OOM on large books!).
   */
  suspend fun uploadPdfStream(
    host: String,
    port: Int,
    pin: String,
    title: String,
    knownLength: Long,
    openStream: () -> InputStream?,
    format: String = "PDF",
    openOnPc: Boolean = false,
    pageIndex: Int = 0,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val input = openStream()
        ?: throw IllegalStateException("No se pudo abrir el archivo local de \"$title\".")
      input.use { source ->
        val encodedTitle = URLEncoder.encode(title, "UTF-8")
        val isMd = format.equals("MARKDOWN", ignoreCase = true)
        val fmtParam = if (isMd) "&format=MARKDOWN" else "&format=PDF"
        val openFlag = if (openOnPc) "&open=1&page=$pageIndex" else ""
        val conn = openConnection(
          "http://$host:$port/api/pdf?title=$encodedTitle$fmtParam$openFlag",
          "POST",
          pin = pin,
          timeoutMs = 120_000,
        )
        try {
          conn.doOutput = true
          conn.setRequestProperty(
            "Content-Type",
            if (isMd) "text/markdown; charset=utf-8" else "application/pdf",
          )
          if (knownLength > 0L) {
            conn.setFixedLengthStreamingMode(knownLength)
          } else {
            conn.setChunkedStreamingMode(64 * 1024)
          }
          conn.outputStream.use { out ->
            source.copyTo(out, bufferSize = 64 * 1024)
          }

          val code = conn.responseCode
          val body = readStreamText(conn, code)
          if (code == 401) throw IllegalStateException("PIN incorrecto.")
          if (code == 429) throw IllegalStateException("Demasiados intentos de PIN. Esperá un minuto.")
          if (code !in 200..299) {
            throw IllegalStateException(extractError(body) ?: "Error subiendo \"$title\" a la PC (HTTP $code).")
          }
        } finally {
          conn.disconnect()
        }
      }
    }
  }

  suspend fun sendHandoffToPc(
    host: String,
    port: Int,
    pin: String,
    title: String,
    pageIndex: Int,
  ): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val conn = openConnection("http://$host:$port/api/handoff", "POST", pin = pin, timeoutMs = 6000)
      try {
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val payload = json.encodeToString(HandoffRequestPayload.serializer(), HandoffRequestPayload(title, pageIndex))
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val body = readStreamText(conn, code)
        if (code == 401) throw IllegalStateException("PIN incorrecto.")
        if (code !in 200..299) {
          throw IllegalStateException(extractError(body) ?: "Error enviando Handoff (HTTP $code).")
        }
      } finally {
        conn.disconnect()
      }
    }
  }

  private fun parseRemoteDocs(root: JsonObject): List<WifiRemoteDoc> {
    val arr = root["documents"]?.jsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
      runCatching {
        val o = el.jsonObject
        WifiRemoteDoc(
          id = o["id"]?.jsonPrimitive?.content ?: return@runCatching null,
          title = o["title"]?.jsonPrimitive?.content ?: return@runCatching null,
          format = o["format"]?.jsonPrimitive?.content ?: "PDF",
          pageCount = o["pageCount"]?.jsonPrimitive?.intOrNull ?: 0,
          currentPage = o["currentPage"]?.jsonPrimitive?.intOrNull ?: 0,
          fileSizeBytes = o["fileSizeBytes"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
        )
      }.getOrNull()
    }
  }

  private fun openConnection(url: String, method: String, pin: String?, timeoutMs: Int): HttpURLConnection {
    return (URL(url).openConnection() as HttpURLConnection).apply {
      requestMethod = method
      connectTimeout = 4500
      readTimeout = timeoutMs
      useCaches = false
      if (!pin.isNullOrBlank()) {
        setRequestProperty("X-Lumen-Pin", pin.trim())
      }
    }
  }

  private fun readStreamText(conn: HttpURLConnection, code: Int): String {
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
  }

  private fun extractError(body: String): String? {
    return runCatching {
      json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
    }.getOrNull()
  }
}
