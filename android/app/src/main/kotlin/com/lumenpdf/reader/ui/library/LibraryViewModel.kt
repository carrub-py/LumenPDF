package com.lumenpdf.reader.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.data.AppUpdateInfo
import com.lumenpdf.reader.data.LumenRepository
import com.lumenpdf.reader.data.ReaderPreferencesStore
import com.lumenpdf.reader.data.UpdateChecker
import com.lumenpdf.reader.data.WifiPeerInfo
import com.lumenpdf.reader.data.WifiSyncClient
import com.lumenpdf.reader.model.LibrarySort
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReadingStatsSummary
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibrarySection(val label: String) {
  ALL("Biblioteca"),
  RECENT("Recientes"),
  FAVORITES("Favoritos"),
  ANNOTATED("Con marcas"),
}

data class LibraryUiState(
  val documents: List<PdfDocumentRecord> = emptyList(),
  val allDocumentsCount: Int = 0,
  val collections: List<PdfCollection> = emptyList(),
  val collectionCounts: Map<String, Int> = emptyMap(),
  val readingStats: ReadingStatsSummary = ReadingStatsSummary(),
  val selectedSection: LibrarySection = LibrarySection.ALL,
  val selectedCollectionId: String? = null,
  val searchQuery: String = "",
  val sort: LibrarySort = LibrarySort.RECENT,
  val isGridView: Boolean = true,
  val isImporting: Boolean = false,
  val isSyncingDrive: Boolean = false,
  val statusMessage: String? = null,
  val continueReadingDoc: PdfDocumentRecord? = null,
  val appDarkMode: Boolean? = null,
  val linkedDriveSyncUri: String? = null,
  val linkedDriveSyncName: String? = null,
  val linkedDrivePdfFolderUri: String? = null,
  val linkedDrivePdfFolderName: String? = null,
  val autoSyncOnOpen: Boolean = true,
  val lastDriveSyncAt: Long = 0L,
  val lastDriveSyncSummary: String? = null,
  val isDiscoveringWifi: Boolean = false,
  val isSyncingWifi: Boolean = false,
  val discoveredWifiPeers: List<WifiPeerInfo> = emptyList(),
  val lastWifiHost: String? = null,
  val lastWifiPort: Int = WifiSyncClient.DEFAULT_HTTP_PORT,
  val lastWifiPin: String? = null,
  val lastWifiDeviceName: String? = null,
  val updateInfo: AppUpdateInfo? = null,
)

class LibraryViewModel(
  private val repository: LumenRepository,
  private val preferencesStore: ReaderPreferencesStore,
) : ViewModel() {

  private val selectedSection = MutableStateFlow(LibrarySection.ALL)
  private val selectedCollectionId = MutableStateFlow<String?>(null)
  private val searchQuery = MutableStateFlow("")
  private val sort = MutableStateFlow(LibrarySort.RECENT)
  private val isGridView = MutableStateFlow(true)
  private val isImporting = MutableStateFlow(false)
  private val isSyncingDrive = MutableStateFlow(false)
  private val isDiscoveringWifi = MutableStateFlow(false)
  private val isSyncingWifi = MutableStateFlow(false)
  private val discoveredWifiPeers = MutableStateFlow<List<WifiPeerInfo>>(emptyList())
  private val updateInfo = MutableStateFlow<AppUpdateInfo?>(null)
  private val statusMessage = MutableStateFlow<String?>(null)

  private data class FilterState(
    val section: LibrarySection,
    val collectionId: String?,
    val query: String,
    val sort: LibrarySort,
    val isGrid: Boolean,
  )

  private data class MetaState(
    val isImporting: Boolean,
    val isSyncingDrive: Boolean,
    val statusMessage: String?,
    val prefs: com.lumenpdf.reader.model.ReaderPreferences,
    val readingStats: ReadingStatsSummary,
  )

  private data class NetworkState(
    val isDiscoveringWifi: Boolean,
    val isSyncingWifi: Boolean,
    val peers: List<WifiPeerInfo>,
    val updateInfo: AppUpdateInfo?,
  )

  private val filterFlow = combine(
    selectedSection,
    selectedCollectionId,
    searchQuery,
    sort,
    isGridView,
  ) { section, collectionId, query, sortMode, grid ->
    FilterState(section, collectionId, query, sortMode, grid)
  }

  private val metaFlow = combine(
    isImporting,
    isSyncingDrive,
    statusMessage,
    preferencesStore.state,
    repository.readingStats,
  ) { importing, syncing, msg, prefs, stats ->
    MetaState(importing, syncing, msg, prefs, stats)
  }

  private val networkFlow = combine(
    isDiscoveringWifi,
    isSyncingWifi,
    discoveredWifiPeers,
    updateInfo,
  ) { discovering, wifiSyncing, peers, upd ->
    NetworkState(discovering, wifiSyncing, peers, upd)
  }

  val uiState: StateFlow<LibraryUiState> = combine(
    repository.documents,
    repository.collections,
    filterFlow,
    metaFlow,
    networkFlow,
  ) { docs, cols, filter, meta, net ->
    val collectionCounts = docs
      .filter { it.collectionId != null }
      .groupingBy { it.collectionId!! }
      .eachCount()

    val filtered = docs.filter { doc ->
      val matchesFilter = if (filter.collectionId != null) {
        doc.collectionId == filter.collectionId
      } else {
        when (filter.section) {
          LibrarySection.ALL -> true
          LibrarySection.RECENT -> doc.lastOpenedAt > 0L
          LibrarySection.FAVORITES -> doc.isFavorite
          LibrarySection.ANNOTATED -> doc.totalAnnotations > 0 || doc.bookmarkCount > 0
        }
      }
      val matchesQuery = filter.query.isBlank() ||
        doc.title.contains(filter.query.trim(), ignoreCase = true)
      matchesFilter && matchesQuery
    }

    val sorted = when (filter.sort) {
      LibrarySort.RECENT -> filtered.sortedWith(
        compareByDescending<PdfDocumentRecord> { it.lastOpenedAt }
          .thenByDescending { it.addedAt },
      )
      LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
      LibrarySort.ADDED -> filtered.sortedByDescending { it.addedAt }
      LibrarySort.PROGRESS -> filtered.sortedByDescending { it.progressFraction }
    }

    val continueDoc = if (
      filter.collectionId == null &&
      filter.query.isBlank() &&
      (filter.section == LibrarySection.ALL || filter.section == LibrarySection.RECENT)
    ) {
      docs.maxByOrNull { it.lastOpenedAt }
    } else {
      null
    }

    LibraryUiState(
      documents = sorted,
      allDocumentsCount = docs.size,
      collections = cols,
      collectionCounts = collectionCounts,
      readingStats = meta.readingStats,
      selectedSection = filter.section,
      selectedCollectionId = filter.collectionId,
      searchQuery = filter.query,
      sort = filter.sort,
      isGridView = filter.isGrid,
      isImporting = meta.isImporting,
      isSyncingDrive = meta.isSyncingDrive,
      statusMessage = meta.statusMessage,
      continueReadingDoc = continueDoc,
      appDarkMode = meta.prefs.appDarkMode,
      linkedDriveSyncUri = meta.prefs.linkedDriveSyncUri,
      linkedDriveSyncName = meta.prefs.linkedDriveSyncName,
      linkedDrivePdfFolderUri = meta.prefs.linkedDrivePdfFolderUri,
      linkedDrivePdfFolderName = meta.prefs.linkedDrivePdfFolderName,
      autoSyncOnOpen = meta.prefs.autoSyncOnOpen,
      lastDriveSyncAt = meta.prefs.lastDriveSyncAt,
      lastDriveSyncSummary = meta.prefs.lastDriveSyncSummary,
      isDiscoveringWifi = net.isDiscoveringWifi,
      isSyncingWifi = net.isSyncingWifi,
      discoveredWifiPeers = net.peers,
      lastWifiHost = meta.prefs.lastWifiHost,
      lastWifiPort = meta.prefs.lastWifiPort,
      lastWifiPin = meta.prefs.lastWifiPin,
      lastWifiDeviceName = meta.prefs.lastWifiDeviceName,
      updateInfo = net.updateInfo,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = LibraryUiState(),
  )

  init {
    viewModelScope.launch {
      repository.ensureWelcomeGuideIfEmpty()
      val prefs = preferencesStore.state.value
      val linked = prefs.linkedDriveSyncUri
      if (!linked.isNullOrBlank() && prefs.autoSyncOnOpen) {
        syncLinkedDrive(silent = true)
      }
      // Silent background check for GitHub Releases updates
      launch {
        updateInfo.value = UpdateChecker.checkLatestRelease()
      }
    }
  }

  fun selectSection(section: LibrarySection) {
    selectedCollectionId.value = null
    selectedSection.value = section
  }

  fun selectCollection(collectionId: String) {
    selectedCollectionId.value = collectionId
  }

  fun onSearchChange(query: String) {
    searchQuery.value = query
  }

  fun onSortChange(newSort: LibrarySort) {
    sort.value = newSort
  }

  fun toggleViewMode() {
    isGridView.value = !isGridView.value
  }

  fun toggleAppTheme(currentDark: Boolean) {
    preferencesStore.update { it.copy(appDarkMode = !currentDark) }
  }

  fun clearStatusMessage() {
    statusMessage.value = null
  }

  fun thumbnailFileFor(documentId: String): File = repository.getThumbnailFile(documentId)

  fun importPdfUris(uris: List<Uri>, onSingleImported: ((String) -> Unit)? = null) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      isImporting.value = true
      try {
        if (uris.size == 1) {
          val res = repository.importPdfUri(uris.first(), collectionId = selectedCollectionId.value)
          res.onSuccess { doc ->
            statusMessage.value = "Agregado: ${doc.title}"
            onSingleImported?.invoke(doc.id)
          }.onFailure { err ->
            statusMessage.value = err.message ?: "No se pudo importar el PDF."
          }
        } else {
          val count = repository.importMultipleUris(uris, collectionId = selectedCollectionId.value)
          statusMessage.value = if (count > 0) {
            "Se importaron $count PDFs a tu biblioteca"
          } else {
            "No se encontraron PDFs nuevos para importar"
          }
        }
      } finally {
        isImporting.value = false
      }
    }
  }

  fun importFolder(treeUri: Uri?) {
    if (treeUri == null) return
    viewModelScope.launch {
      isImporting.value = true
      try {
        val count = repository.importFolderTree(treeUri, collectionId = selectedCollectionId.value)
        statusMessage.value = if (count > 0) {
          "Se importaron $count PDFs de la carpeta"
        } else {
          "No se encontraron PDFs nuevos en esa carpeta"
        }
      } finally {
        isImporting.value = false
      }
    }
  }

  fun createSamplePdf(onOpen: (String) -> Unit) {
    viewModelScope.launch {
      isImporting.value = true
      try {
        val doc = repository.createWelcomeGuideDocument()
        onOpen(doc.id)
      } finally {
        isImporting.value = false
      }
    }
  }

  fun exportBackup(destinationUri: Uri) {
    viewModelScope.launch {
      isImporting.value = true
      try {
        val res = repository.exportBackupToUri(destinationUri)
        statusMessage.value = res.fold(
          onSuccess = { "Respaldo de anotaciones y colecciones guardado" },
          onFailure = { err -> "Error al respaldar: ${err.message}" },
        )
      } finally {
        isImporting.value = false
      }
    }
  }

  fun importBackup(sourceUri: Uri) {
    viewModelScope.launch {
      isImporting.value = true
      try {
        val res = repository.importBackupFromUri(sourceUri)
        statusMessage.value = res.fold(
          onSuccess = { r ->
            "Restaurado: ${r.annotationsRestored} marcas/notas, ${r.bookmarksRestored} marcadores, ${r.collectionsRestored} colecciones"
          },
          onFailure = { err -> "No se pudo restaurar el respaldo: ${err.message}" },
        )
      } finally {
        isImporting.value = false
      }
    }
  }

  fun linkAndSyncDriveUri(uri: Uri) {
    viewModelScope.launch {
      preferencesStore.update {
        it.copy(linkedDriveSyncUri = uri.toString())
      }
      syncLinkedDrive(silent = false)
    }
  }

  fun syncLinkedDrive(silent: Boolean = false) {
    val prefs = preferencesStore.state.value
    val uriStr = prefs.linkedDriveSyncUri
    val pdfFolderStr = prefs.linkedDrivePdfFolderUri
    if (uriStr.isNullOrBlank() && pdfFolderStr.isNullOrBlank()) return
    if (isSyncingDrive.value) return
    viewModelScope.launch {
      isSyncingDrive.value = true
      try {
        var importedDrivePdfs = 0
        if (!pdfFolderStr.isNullOrBlank()) {
          importedDrivePdfs = repository.importFolderTree(Uri.parse(pdfFolderStr))
        }
        if (!uriStr.isNullOrBlank()) {
          val res = repository.syncBidirectionallyWithUri(Uri.parse(uriStr))
          res.onSuccess { out ->
            val summary = buildString {
              if (importedDrivePdfs > 0) append("+$importedDrivePdfs PDFs")
              if (out.annotationsMerged > 0) {
                if (isNotEmpty()) append(", ")
                append("${out.annotationsMerged} marcas")
              }
              if (out.bookmarksMerged > 0) {
                if (isNotEmpty()) append(", ")
                append("${out.bookmarksMerged} marcadores")
              }
              if (isEmpty()) append("Todo al día")
              if (!out.wroteBackToCloud) append(" (solo lectura)")
            }
            preferencesStore.update {
              it.copy(
                linkedDriveSyncName = out.displayName,
                lastDriveSyncAt = System.currentTimeMillis(),
                lastDriveSyncSummary = summary,
              )
            }
            if (!silent) {
              statusMessage.value = if (out.wroteBackToCloud) {
                "Drive sincronizado (${out.displayName}: $summary)"
              } else {
                "Importado desde Drive ($summary). Elegí \"Crear nuevo en Drive\" si querés escritura directa."
              }
            }
          }.onFailure { err ->
            if (!silent) {
              statusMessage.value = "No se pudo sincronizar Drive: ${err.message}"
            }
          }
        } else if (!silent) {
          statusMessage.value = if (importedDrivePdfs > 0) {
            "Carpeta Drive sincronizada (+$importedDrivePdfs PDFs nuevos)"
          } else {
            "Carpeta de PDFs en Drive al día"
          }
        }
      } finally {
        isSyncingDrive.value = false
      }
    }
  }

  fun linkDrivePdfFolder(treeUri: Uri?) {
    if (treeUri == null) return
    viewModelScope.launch {
      val name = repository.getFolderDisplayName(treeUri)
      preferencesStore.update {
        it.copy(
          linkedDrivePdfFolderUri = treeUri.toString(),
          linkedDrivePdfFolderName = name,
        )
      }
      syncLinkedDrive(silent = false)
    }
  }

  fun unlinkDrivePdfFolder() {
    preferencesStore.update {
      it.copy(linkedDrivePdfFolderUri = null, linkedDrivePdfFolderName = null)
    }
    statusMessage.value = "Carpeta de PDFs en Drive desvinculada"
  }

  // --- Wi-Fi Local Direct Sync & Live Handoff ---

  fun discoverWifiPcs() {
    if (isDiscoveringWifi.value) return
    viewModelScope.launch {
      isDiscoveringWifi.value = true
      try {
        val peers = WifiSyncClient.discoverPeers(timeoutMs = 2400L)
        discoveredWifiPeers.value = peers
        if (peers.isEmpty()) {
          val lastHost = preferencesStore.state.value.lastWifiHost
          val lastPort = preferencesStore.state.value.lastWifiPort
          if (!lastHost.isNullOrBlank()) {
            WifiSyncClient.pingHost(lastHost, lastPort).onSuccess { peer ->
              discoveredWifiPeers.value = listOf(peer)
            }
          }
        }
      } finally {
        isDiscoveringWifi.value = false
      }
    }
  }

  fun syncWithWifiPc(
    host: String,
    port: Int,
    pin: String,
    syncPdfsBothWays: Boolean = true,
    handoffFromPcOpenDoc: ((String) -> Unit)? = null,
  ) {
    val cleanHost = host.trim()
    val cleanPin = pin.trim()
    if (cleanHost.isBlank() || cleanPin.length < 4) {
      statusMessage.value = "Ingresá la IP de la PC y el PIN de 4 dígitos."
      return
    }
    if (isSyncingWifi.value) return
    viewModelScope.launch {
      isSyncingWifi.value = true
      try {
        val pingRes = WifiSyncClient.pingHost(cleanHost, port)
        val deviceName = pingRes.getOrNull()?.deviceName ?: cleanHost

        // 1. Exchange & merge annotations, notes, bookmarks, collections, and progress
        val localJson = repository.buildCurrentBackupJson()
        val syncRes = WifiSyncClient.syncBidirectionally(cleanHost, port, cleanPin, localJson)
        val exchange = syncRes.getOrElse { err ->
          statusMessage.value = err.message ?: "No se pudo conectar por Wi-Fi con $cleanHost:$port"
          return@launch
        }

        preferencesStore.update {
          it.copy(
            lastWifiHost = cleanHost,
            lastWifiPort = port,
            lastWifiPin = cleanPin,
            lastWifiDeviceName = deviceName,
          )
        }

        // 2. Download missing PDFs from PC -> Android (or the active Handoff PDF!)
        var downloadedCount = 0
        var uploadedCount = 0
        val localDocsBefore = repository.documents.value
        val localTitlesLower = localDocsBefore.map { it.title.trim().lowercase() }.toMutableSet()

        val targetsToDownload = if (handoffFromPcOpenDoc != null && !exchange.activeDocTitle.isNullOrBlank()) {
          exchange.remoteDocuments.filter {
            it.title.trim().equals(exchange.activeDocTitle.trim(), ignoreCase = true)
          }
        } else if (syncPdfsBothWays) {
          exchange.remoteDocuments
        } else {
          emptyList()
        }

        for (rDoc in targetsToDownload) {
          if (localTitlesLower.contains(rDoc.title.trim().lowercase())) continue
          val isMd = rDoc.format.equals("MARKDOWN", ignoreCase = true)
          val tmpFile = repository.allocateManagedPdfFile("wifi_dl", isMarkdown = isMd)
          val dl = WifiSyncClient.downloadPdfToFile(cleanHost, port, cleanPin, rDoc.title, tmpFile)
          if (dl.isSuccess) {
            val imported = repository.importDownloadedLocalPdf(
              localFile = tmpFile,
              title = rDoc.title,
              initialPage = rDoc.currentPage,
              format = rDoc.format,
            )
            if (imported.isSuccess) {
              downloadedCount++
              localTitlesLower.add(rDoc.title.trim().lowercase())
            } else {
              tmpFile.delete()
            }
          } else {
            tmpFile.delete()
          }
        }

        // 3. Apply merged annotations/progress now that downloaded PDFs exist in SQLite!
        val restored = repository.applyRemoteBackupJson(exchange.mergedBackupJson)

        // 4. Upload local Android PDFs missing on PC (when doing full sync) via zero-OOM streaming
        if (syncPdfsBothWays && handoffFromPcOpenDoc == null) {
          val remoteTitlesLower = exchange.remoteDocuments.map { it.title.trim().lowercase() }.toSet()
          for (localDoc in localDocsBefore) {
            if (localDoc.title.startsWith("Guía rápida de LumenPDF")) continue
            if (remoteTitlesLower.contains(localDoc.title.trim().lowercase())) continue
            val up = repository.uploadDocumentToWifiPeer(cleanHost, port, cleanPin, localDoc)
            if (up.isSuccess) uploadedCount++
          }
        }

        // 5. If Handoff from PC was requested, open that exact PDF at PC's current page!
        if (handoffFromPcOpenDoc != null) {
          val activeTitle = exchange.activeDocTitle
          if (activeTitle.isNullOrBlank()) {
            statusMessage.value = "No hay ningún PDF abierto en la PC ahora mismo (sync completado)."
          } else {
            val targetDoc = repository.findDocumentByTitle(activeTitle)
            if (targetDoc != null) {
              repository.updateProgress(targetDoc.id, exchange.activeDocPage, targetDoc.pageCount)
              statusMessage.value = "Continuando desde PC: ${targetDoc.title} (Pág. ${exchange.activeDocPage + 1})"
              handoffFromPcOpenDoc(targetDoc.id)
            } else {
              statusMessage.value = "No se pudo transferir \"$activeTitle\" desde la PC."
            }
          }
        } else {
          val summary = listOfNotNull(
            if (downloadedCount > 0) "+$downloadedCount PDFs de PC" else null,
            if (uploadedCount > 0) "$uploadedCount enviados a PC" else null,
            if (restored.annotationsRestored > 0) "${restored.annotationsRestored} marcas" else null,
          ).joinToString(", ").ifEmpty { "Todo al día" }
          statusMessage.value = "Wi-Fi Sync con $deviceName: $summary"
        }
      } finally {
        isSyncingWifi.value = false
      }
    }
  }

  fun sendDocumentToPcViaWifi(doc: PdfDocumentRecord) {
    val prefs = preferencesStore.state.value
    val host = prefs.lastWifiHost
    val port = prefs.lastWifiPort
    val pin = prefs.lastWifiPin
    if (host.isNullOrBlank() || pin.isNullOrBlank()) {
      statusMessage.value = "Primero conectá tu PC en el botón Wi-Fi (arriba) ingresando el PIN."
      return
    }
    if (isSyncingWifi.value) return
    viewModelScope.launch {
      isSyncingWifi.value = true
      try {
        repository.uploadDocumentToWifiPeer(
          host = host,
          port = port,
          pin = pin,
          document = doc,
          openOnPc = false,
          pageIndex = doc.currentPage,
        )
        val localJson = repository.buildCurrentBackupJson()
        WifiSyncClient.syncBidirectionally(host, port, pin, localJson).onSuccess { ex ->
          repository.applyRemoteBackupJson(ex.mergedBackupJson)
        }
        val handoff = WifiSyncClient.sendHandoffToPc(host, port, pin, doc.title, doc.currentPage)
        statusMessage.value = handoff.fold(
          onSuccess = { "Enviado a la PC: ${doc.title} (Pág. ${doc.currentPage + 1})" },
          onFailure = { err -> "Error enviando a la PC: ${err.message}" },
        )
      } finally {
        isSyncingWifi.value = false
      }
    }
  }

  fun checkForUpdatesManual() {
    viewModelScope.launch {
      val info = UpdateChecker.checkLatestRelease()
      updateInfo.value = info
      statusMessage.value = when {
        !info.ok -> "No se pudo comprobar actualizaciones: ${info.error}"
        info.hasUpdate -> "¡Nueva versión disponible: v${info.latestVersion}!"
        else -> "Ya tenés la última versión (v${info.currentVersion})"
      }
    }
  }

  fun syncIfAutoEnabled() {
    val prefs = preferencesStore.state.value
    if (!prefs.linkedDriveSyncUri.isNullOrBlank() && prefs.autoSyncOnOpen) {
      syncLinkedDrive(silent = true)
    }
  }

  fun setAutoSyncOnOpen(enabled: Boolean) {
    preferencesStore.update { it.copy(autoSyncOnOpen = enabled) }
  }

  fun unlinkDriveSync() {
    preferencesStore.update {
      it.copy(
        linkedDriveSyncUri = null,
        linkedDriveSyncName = null,
        lastDriveSyncSummary = null,
      )
    }
    statusMessage.value = "Sincronización con Drive desvinculada"
  }

  fun toggleFavorite(doc: PdfDocumentRecord) {
    viewModelScope.launch {
      repository.toggleFavorite(doc.id, !doc.isFavorite)
    }
  }

  fun renameDocument(documentId: String, newTitle: String) {
    viewModelScope.launch {
      repository.renameDocument(documentId, newTitle)
    }
  }

  fun assignCollection(documentId: String, collectionId: String?) {
    viewModelScope.launch {
      repository.assignCollection(documentId, collectionId)
    }
  }

  fun deleteDocument(doc: PdfDocumentRecord) {
    viewModelScope.launch {
      repository.deleteDocument(doc)
      statusMessage.value = "Eliminado de la biblioteca: ${doc.title}"
    }
  }

  fun createCollection(name: String, colorArgb: Int) {
    viewModelScope.launch {
      repository.createCollection(name, colorArgb)
    }
  }

  fun deleteCollection(collectionId: String) {
    viewModelScope.launch {
      if (selectedCollectionId.value == collectionId) {
        selectedCollectionId.value = null
      }
      repository.deleteCollection(collectionId)
    }
  }

  companion object {
    fun factory(
      repository: LumenRepository,
      preferencesStore: ReaderPreferencesStore,
    ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return LibraryViewModel(repository, preferencesStore) as T
      }
    }
  }
}
