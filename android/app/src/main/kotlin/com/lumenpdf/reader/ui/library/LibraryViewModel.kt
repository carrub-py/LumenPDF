package com.lumenpdf.reader.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lumenpdf.reader.data.LumenRepository
import com.lumenpdf.reader.data.ReaderPreferencesStore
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
  val autoSyncOnOpen: Boolean = true,
  val lastDriveSyncAt: Long = 0L,
  val lastDriveSyncSummary: String? = null,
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

  val uiState: StateFlow<LibraryUiState> = combine(
    repository.documents,
    repository.collections,
    filterFlow,
    metaFlow,
  ) { docs, cols, filter, meta ->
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
      autoSyncOnOpen = meta.prefs.autoSyncOnOpen,
      lastDriveSyncAt = meta.prefs.lastDriveSyncAt,
      lastDriveSyncSummary = meta.prefs.lastDriveSyncSummary,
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
    val uriStr = preferencesStore.state.value.linkedDriveSyncUri ?: return
    if (isSyncingDrive.value) return
    viewModelScope.launch {
      isSyncingDrive.value = true
      try {
        val res = repository.syncBidirectionallyWithUri(Uri.parse(uriStr))
        res.onSuccess { out ->
          val summary = buildString {
            if (out.annotationsMerged > 0) append("${out.annotationsMerged} marcas")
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
      } finally {
        isSyncingDrive.value = false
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
