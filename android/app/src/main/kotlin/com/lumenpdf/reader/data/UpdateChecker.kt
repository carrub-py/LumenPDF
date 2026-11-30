package com.lumenpdf.reader.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AppUpdateInfo(
  val ok: Boolean,
  val hasUpdate: Boolean,
  val currentVersion: String,
  val latestVersion: String,
  val releaseUrl: String,
  val apkDownloadUrl: String? = null,
  val error: String? = null,
)

object UpdateChecker {
  const val CURRENT_VERSION = "2.4.0"
  private const val LATEST_RELEASE_API = "https://api.github.com/repos/carrub-py/LumenPDF/releases/latest"
  private const val RELEASES_PAGE = "https://github.com/carrub-py/LumenPDF/releases/latest"

  private val json = Json { ignoreUnknownKeys = true }

  fun compareSemver(a: String, b: String): Int {
    fun parse(v: String): List<Int> =
      v.trim().removePrefix("v").removePrefix("V").substringBefore("-").split(".")
        .map { it.toIntOrNull() ?: 0 }

    val pa = parse(a)
    val pb = parse(b)
    val len = maxOf(pa.size, pb.size, 3)
    for (i in 0 until len) {
      val diff = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
      if (diff != 0) return diff
    }
    return 0
  }

  suspend fun checkLatestRelease(currentVersion: String = CURRENT_VERSION): AppUpdateInfo =
    withContext(Dispatchers.IO) {
      try {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          connectTimeout = 5000
          readTimeout = 6000
          setRequestProperty("User-Agent", "LumenPDF-Android/$currentVersion")
        }
        try {
          val code = conn.responseCode
          if (code !in 200..299) {
            return@withContext AppUpdateInfo(
              ok = false,
              hasUpdate = false,
              currentVersion = currentVersion,
              latestVersion = currentVersion,
              releaseUrl = RELEASES_PAGE,
              error = if (code == 404) "Todavía no hay lanzamientos publicados." else "HTTP $code",
            )
          }
          val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
          val obj = json.parseToJsonElement(body).jsonObject
          val latestTag = obj["tag_name"]?.jsonPrimitive?.content ?: currentVersion
          val latestClean = latestTag.removePrefix("v").removePrefix("V")
          val releaseUrl = obj["html_url"]?.jsonPrimitive?.content ?: RELEASES_PAGE
          val apkUrl = obj["assets"]?.jsonArray?.firstOrNull { asset ->
            val name = asset.jsonObject["name"]?.jsonPrimitive?.content.orEmpty()
            name.endsWith(".apk", ignoreCase = true)
          }?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.content

          AppUpdateInfo(
            ok = true,
            hasUpdate = compareSemver(latestClean, currentVersion) > 0,
            currentVersion = currentVersion,
            latestVersion = latestClean,
            releaseUrl = releaseUrl,
            apkDownloadUrl = apkUrl ?: releaseUrl,
          )
        } finally {
          conn.disconnect()
        }
      } catch (t: Throwable) {
        AppUpdateInfo(
          ok = false,
          hasUpdate = false,
          currentVersion = currentVersion,
          latestVersion = currentVersion,
          releaseUrl = RELEASES_PAGE,
          error = t.message ?: "Sin conexión a internet",
        )
      }
    }
}
