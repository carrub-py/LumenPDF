package com.lumenpdf.reader.ui.library

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumenpdf.reader.data.UpdateChecker
import com.lumenpdf.reader.data.WifiPeerInfo
import com.lumenpdf.reader.data.WifiSyncClient
import com.lumenpdf.reader.model.LibrarySort
import com.lumenpdf.reader.model.PdfCollection
import com.lumenpdf.reader.model.PdfDocumentRecord
import com.lumenpdf.reader.model.ReadingStatsSummary
import com.lumenpdf.reader.pdf.AnnotationGeometry
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
  viewModel: LibraryViewModel,
  onOpenDocument: (String) -> Unit,
  onOpenAnkiStudio: () -> Unit = {},
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbarHostState = remember { SnackbarHostState() }
  val effectiveDark = uiState.appDarkMode ?: isSystemInDarkTheme()

  var showNewCollectionDialog by remember { mutableStateOf(false) }
  var showStatsBackupDialog by remember { mutableStateOf(false) }
  var showWifiSyncDialog by remember { mutableStateOf(false) }
  var docToRename by remember { mutableStateOf<PdfDocumentRecord?>(null) }
  var docToMove by remember { mutableStateOf<PdfDocumentRecord?>(null) }
  var docToInspect by remember { mutableStateOf<PdfDocumentRecord?>(null) }
  var docToDelete by remember { mutableStateOf<PdfDocumentRecord?>(null) }
  var collectionToDelete by remember { mutableStateOf<PdfCollection?>(null) }

  val supportedDocMimes = remember {
    arrayOf("application/pdf", "text/markdown", "text/x-markdown", "text/plain", "application/octet-stream")
  }

  val pdfPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenMultipleDocuments(),
  ) { uris ->
    if (uris.isNotEmpty()) {
      viewModel.importPdfUris(
        uris = uris,
        onSingleImported = if (uris.size == 1) { id -> onOpenDocument(id) } else null,
      )
    }
  }

  val folderPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { uri ->
    viewModel.importFolder(uri)
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) viewModel.exportBackup(uri)
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.importBackup(uri)
  }

  val linkExistingDriveSyncLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) viewModel.linkAndSyncDriveUri(uri)
  }

  val createNewDriveSyncLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) viewModel.linkAndSyncDriveUri(uri)
  }

  val linkDrivePdfFolderLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { uri ->
    if (uri != null) viewModel.linkDrivePdfFolder(uri)
  }

  LaunchedEffect(uiState.statusMessage) {
    val msg = uiState.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearStatusMessage()
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      val isTabletWide = maxWidth >= 700.dp
      val isCompactPhone = maxWidth < 600.dp

      Row(modifier = Modifier.fillMaxSize()) {
        if (isTabletWide) {
          TabletSidebar(
            uiState = uiState,
            onSelectSection = viewModel::selectSection,
            onSelectCollection = viewModel::selectCollection,
            onNewCollection = { showNewCollectionDialog = true },
            onDeleteCollection = { collectionToDelete = it },
            onImportPdfs = { pdfPickerLauncher.launch(supportedDocMimes) },
            onImportFolder = { folderPickerLauncher.launch(null) },
            onOpenStatsBackup = { showStatsBackupDialog = true },
          )
          VerticalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }

        Column(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding(),
        ) {
          LibraryTopToolbar(
            uiState = uiState,
            isTabletWide = isTabletWide,
            isCompactPhone = isCompactPhone,
            effectiveDark = effectiveDark,
            onSearchChange = viewModel::onSearchChange,
            onSortChange = viewModel::onSortChange,
            onToggleViewMode = viewModel::toggleViewMode,
            onToggleDarkMode = { viewModel.toggleAppTheme(effectiveDark) },
            onOpenAnkiStudio = onOpenAnkiStudio,
            onOpenWifiSync = {
              showWifiSyncDialog = true
              viewModel.discoverWifiPcs()
            },
            onOpenStatsBackup = { showStatsBackupDialog = true },
            onImportPdfs = { pdfPickerLauncher.launch(supportedDocMimes) },
            onImportFolder = { folderPickerLauncher.launch(null) },
          )

          if (!isTabletWide) {
            CompactFilterRow(
              uiState = uiState,
              onSelectSection = viewModel::selectSection,
              onSelectCollection = viewModel::selectCollection,
              onNewCollection = { showNewCollectionDialog = true },
            )
          }

          AnimatedVisibility(visible = uiState.isImporting) {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            )
          }

          if (uiState.documents.isEmpty() && !uiState.isImporting) {
            LibraryEmptyState(
              hasSearch = uiState.searchQuery.isNotBlank(),
              onImportPdfs = { pdfPickerLauncher.launch(supportedDocMimes) },
              onImportFolder = { folderPickerLauncher.launch(null) },
              onCreateSample = { viewModel.createSamplePdf(onOpenDocument) },
            )
          } else if (uiState.isGridView) {
            LazyVerticalGrid(
              columns = GridCells.Adaptive(minSize = if (isCompactPhone) 152.dp else 186.dp),
              contentPadding = PaddingValues(
                horizontal = if (isCompactPhone) 12.dp else 20.dp,
                vertical = 12.dp,
              ),
              horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 10.dp else 16.dp),
              verticalArrangement = Arrangement.spacedBy(if (isCompactPhone) 10.dp else 16.dp),
              modifier = Modifier.fillMaxSize(),
            ) {
              uiState.continueReadingDoc?.let { continueDoc ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "continue_banner") {
                  ContinueReadingBanner(
                    doc = continueDoc,
                    thumbnailFile = viewModel.thumbnailFileFor(continueDoc.id),
                    onContinue = { onOpenDocument(continueDoc.id) },
                  )
                }
              }

              items(uiState.documents, key = { it.id }) { doc ->
                PdfGridCard(
                  doc = doc,
                  thumbnailFile = viewModel.thumbnailFileFor(doc.id),
                  collectionName = uiState.collections.find { it.id == doc.collectionId }?.name,
                  onClick = { onOpenDocument(doc.id) },
                  onToggleFavorite = { viewModel.toggleFavorite(doc) },
                  onSendToPc = { viewModel.sendDocumentToPcViaWifi(doc) },
                  onInspect = { docToInspect = doc },
                  onRename = { docToRename = doc },
                  onMove = { docToMove = doc },
                  onDelete = { docToDelete = doc },
                )
              }
            }
          } else {
            LazyColumn(
              contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.fillMaxSize(),
            ) {
              uiState.continueReadingDoc?.let { continueDoc ->
                item(key = "continue_banner") {
                  ContinueReadingBanner(
                    doc = continueDoc,
                    thumbnailFile = viewModel.thumbnailFileFor(continueDoc.id),
                    onContinue = { onOpenDocument(continueDoc.id) },
                  )
                  Spacer(Modifier.height(6.dp))
                }
              }

              items(uiState.documents, key = { it.id }) { doc ->
                PdfListRow(
                  doc = doc,
                  thumbnailFile = viewModel.thumbnailFileFor(doc.id),
                  collectionName = uiState.collections.find { it.id == doc.collectionId }?.name,
                  onClick = { onOpenDocument(doc.id) },
                  onToggleFavorite = { viewModel.toggleFavorite(doc) },
                  onSendToPc = { viewModel.sendDocumentToPcViaWifi(doc) },
                  onInspect = { docToInspect = doc },
                  onRename = { docToRename = doc },
                  onMove = { docToMove = doc },
                  onDelete = { docToDelete = doc },
                )
              }
            }
          }
        }
      }
    }
  }

  // --- Dialogs ---

  if (showWifiSyncDialog) {
    WifiSyncDialog(
      uiState = uiState,
      onDismiss = { showWifiSyncDialog = false },
      onDiscoverPeers = viewModel::discoverWifiPcs,
      onSyncFull = { host, port, pin, syncPdfs ->
        viewModel.syncWithWifiPc(
          host = host,
          port = port,
          pin = pin,
          syncPdfsBothWays = syncPdfs,
          handoffFromPcOpenDoc = null,
        )
      },
      onContinueFromPc = { host, port, pin ->
        viewModel.syncWithWifiPc(
          host = host,
          port = port,
          pin = pin,
          syncPdfsBothWays = true,
          handoffFromPcOpenDoc = { docId ->
            showWifiSyncDialog = false
            onOpenDocument(docId)
          },
        )
      },
    )
  }

  if (showStatsBackupDialog) {
    StatsAndBackupDialog(
      uiState = uiState,
      onDismiss = { showStatsBackupDialog = false },
      onSyncDriveNow = { viewModel.syncLinkedDrive(silent = false) },
      onLinkExistingDrive = {
        linkExistingDriveSyncLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
      },
      onCreateNewDriveFile = {
        createNewDriveSyncLauncher.launch("lumen_sync.json")
      },
      onLinkDrivePdfFolder = {
        linkDrivePdfFolderLauncher.launch(null)
      },
      onUnlinkDrivePdfFolder = viewModel::unlinkDrivePdfFolder,
      onAutoSyncChange = viewModel::setAutoSyncOnOpen,
      onUnlinkDrive = viewModel::unlinkDriveSync,
      onCheckUpdates = viewModel::checkForUpdatesManual,
      onOpenDownloadUrl = { url ->
        runCatching {
          context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
      },
      onExportBackup = {
        showStatsBackupDialog = false
        val dateStr = AnnotationGeometry.todayDayKey()
        exportBackupLauncher.launch("LumenPDF_respaldo_${dateStr}.json")
      },
      onImportBackup = {
        showStatsBackupDialog = false
        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
      },
    )
  }

  if (showNewCollectionDialog) {
    CreateCollectionDialog(
      onDismiss = { showNewCollectionDialog = false },
      onCreate = { name, color ->
        viewModel.createCollection(name, color)
        showNewCollectionDialog = false
      },
    )
  }

  docToInspect?.let { doc ->
    DocumentDetailsDialog(
      doc = doc,
      collectionName = uiState.collections.find { it.id == doc.collectionId }?.name,
      onDismiss = { docToInspect = null },
      onOpen = {
        docToInspect = null
        onOpenDocument(doc.id)
      },
    )
  }

  docToRename?.let { doc ->
    RenameDocumentDialog(
      currentTitle = doc.title,
      onDismiss = { docToRename = null },
      onConfirm = { newTitle ->
        viewModel.renameDocument(doc.id, newTitle)
        docToRename = null
      },
    )
  }

  docToMove?.let { doc ->
    AssignCollectionDialog(
      documentTitle = doc.title,
      currentCollectionId = doc.collectionId,
      collections = uiState.collections,
      onDismiss = { docToMove = null },
      onSelect = { colId ->
        viewModel.assignCollection(doc.id, colId)
        docToMove = null
      },
      onCreateNew = {
        docToMove = null
        showNewCollectionDialog = true
      },
    )
  }

  docToDelete?.let { doc ->
    AlertDialog(
      onDismissRequest = { docToDelete = null },
      title = { Text("Quitar de la biblioteca") },
      text = {
        Text(
          "Se quitará \"${doc.title}\" junto con sus marcadores y marcas guardadas en LumenPDF. El archivo original en tu dispositivo no se borra.",
        )
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.deleteDocument(doc)
            docToDelete = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text("Quitar")
        }
      },
      dismissButton = {
        TextButton(onClick = { docToDelete = null }) { Text("Cancelar") }
      },
    )
  }

  collectionToDelete?.let { col ->
    AlertDialog(
      onDismissRequest = { collectionToDelete = null },
      title = { Text("Eliminar colección") },
      text = { Text("¿Eliminar la colección \"${col.name}\"? Los PDFs dentro seguirán en tu biblioteca.") },
      confirmButton = {
        Button(
          onClick = {
            viewModel.deleteCollection(col.id)
            collectionToDelete = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) { Text("Eliminar") }
      },
      dismissButton = {
        TextButton(onClick = { collectionToDelete = null }) { Text("Cancelar") }
      },
    )
  }
}

@Composable
private fun TabletSidebar(
  uiState: LibraryUiState,
  onSelectSection: (LibrarySection) -> Unit,
  onSelectCollection: (String) -> Unit,
  onNewCollection: () -> Unit,
  onDeleteCollection: (PdfCollection) -> Unit,
  onImportPdfs: () -> Unit,
  onImportFolder: () -> Unit,
  onOpenStatsBackup: () -> Unit,
) {
  Column(
    modifier = Modifier
      .width(252.dp)
      .fillMaxHeight()
      .background(MaterialTheme.colorScheme.surface)
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(horizontal = 14.dp, vertical = 16.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.size(40.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp),
          )
        }
      }
      Spacer(Modifier.width(12.dp))
      Column {
        Text(
          text = "LumenPDF 2.4",
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "${uiState.allDocumentsCount} documentos",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(14.dp))

    Button(
      onClick = onImportPdfs,
      modifier = Modifier
        .fillMaxWidth()
        .height(44.dp),
      shape = RoundedCornerShape(12.dp),
    ) {
      Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text("Agregar PDF / MD")
    }

    Spacer(Modifier.height(8.dp))

    OutlinedButton(
      onClick = onImportFolder,
      modifier = Modifier
        .fillMaxWidth()
        .height(40.dp),
      shape = RoundedCornerShape(12.dp),
    ) {
      Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text("Importar carpeta", style = MaterialTheme.typography.labelLarge)
    }

    Spacer(Modifier.height(14.dp))

    SidebarNavItem(
      label = LibrarySection.ALL.label,
      icon = Icons.Rounded.PictureAsPdf,
      selected = uiState.selectedCollectionId == null && uiState.selectedSection == LibrarySection.ALL,
      onClick = { onSelectSection(LibrarySection.ALL) },
    )
    SidebarNavItem(
      label = LibrarySection.RECENT.label,
      icon = Icons.Rounded.History,
      selected = uiState.selectedCollectionId == null && uiState.selectedSection == LibrarySection.RECENT,
      onClick = { onSelectSection(LibrarySection.RECENT) },
    )
    SidebarNavItem(
      label = LibrarySection.FAVORITES.label,
      icon = Icons.Rounded.Star,
      selected = uiState.selectedCollectionId == null && uiState.selectedSection == LibrarySection.FAVORITES,
      onClick = { onSelectSection(LibrarySection.FAVORITES) },
    )
    SidebarNavItem(
      label = LibrarySection.ANNOTATED.label,
      icon = Icons.Rounded.Draw,
      selected = uiState.selectedCollectionId == null && uiState.selectedSection == LibrarySection.ANNOTATED,
      onClick = { onSelectSection(LibrarySection.ANNOTATED) },
    )

    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    Spacer(Modifier.height(10.dp))

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "COLECCIONES",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      IconButton(
        onClick = onNewCollection,
        modifier = Modifier.size(28.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.CreateNewFolder,
          contentDescription = "Nueva colección",
          modifier = Modifier.size(18.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
      }
    }

    Spacer(Modifier.height(4.dp))

    LazyColumn(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      if (uiState.collections.isEmpty()) {
        item {
          Text(
            text = "Organizá tus PDFs por materia, libro o proyecto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
      items(uiState.collections, key = { it.id }) { col ->
        val selected = uiState.selectedCollectionId == col.id
        val count = uiState.collectionCounts[col.id] ?: 0
        Surface(
          color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onSelectCollection(col.id) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(col.colorArgb)),
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = col.name,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            if (count > 0) {
              Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(Modifier.width(4.dp))
            }
            IconButton(
              onClick = { onDeleteCollection(col) },
              modifier = Modifier.size(22.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Eliminar colección",
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
              )
            }
          }
        }
      }
    }

    Spacer(Modifier.height(10.dp))

    // Reading Stats & Backup Summary Card
    Surface(
      onClick = onOpenStatsBackup,
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
      shape = RoundedCornerShape(14.dp),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              Icons.Rounded.Insights,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("Tu lectura", style = MaterialTheme.typography.labelLarge)
          }
          if (uiState.readingStats.streakDays > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Rounded.LocalFireDepartment,
                contentDescription = null,
                tint = Color(0xFFFF8F00),
                modifier = Modifier.size(15.dp),
              )
              Text(
                "${uiState.readingStats.streakDays}d",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFFF8F00),
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
        Text(
          text = "Hoy: ${AnnotationGeometry.formatReadingDuration(uiState.readingStats.todaySeconds)}  •  Total: ${AnnotationGeometry.formatReadingDuration(uiState.readingStats.totalSeconds)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Respaldo y estadísticas →",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}

@Composable
private fun SidebarNavItem(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
    shape = RoundedCornerShape(12.dp),
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 2.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (selected) {
          MaterialTheme.colorScheme.onPrimaryContainer
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.size(20.dp),
      )
      Spacer(Modifier.width(12.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) {
          MaterialTheme.colorScheme.onPrimaryContainer
        } else {
          MaterialTheme.colorScheme.onSurface
        },
      )
    }
  }
}

@Composable
private fun LibraryTopToolbar(
  uiState: LibraryUiState,
  isTabletWide: Boolean,
  isCompactPhone: Boolean,
  effectiveDark: Boolean,
  onSearchChange: (String) -> Unit,
  onSortChange: (LibrarySort) -> Unit,
  onToggleViewMode: () -> Unit,
  onToggleDarkMode: () -> Unit,
  onOpenAnkiStudio: () -> Unit,
  onOpenWifiSync: () -> Unit,
  onOpenStatsBackup: () -> Unit,
  onImportPdfs: () -> Unit,
  onImportFolder: () -> Unit,
) {
  var showSortMenu by remember { mutableStateOf(false) }

  if (isCompactPhone) {
    // Clean 2-row responsive phone layout so search & buttons never squish on 360dp-420dp phones
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "LumenPDF",
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
          modifier = Modifier.weight(1f),
        )

        Surface(
          color = MaterialTheme.colorScheme.tertiaryContainer,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpenAnkiStudio() },
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Layers,
              contentDescription = "Anki Studio",
              tint = MaterialTheme.colorScheme.onTertiaryContainer,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = "Anki",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
          }
        }

        Surface(
          color = if (uiState.lastWifiHost != null) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpenWifiSync() },
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          ) {
            Icon(
              imageVector = if (uiState.isSyncingWifi) Icons.Rounded.Sync else Icons.Rounded.Wifi,
              contentDescription = "Wi-Fi Sync PC",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(text = "Wi-Fi", style = MaterialTheme.typography.labelSmall)
          }
        }

        Surface(
          color = if (uiState.linkedDriveSyncUri != null) {
            MaterialTheme.colorScheme.secondaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceVariant
          },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onOpenStatsBackup() },
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
          ) {
            Icon(
              imageVector = when {
                uiState.isSyncingDrive -> Icons.Rounded.Sync
                uiState.linkedDriveSyncUri != null -> Icons.Rounded.CloudDone
                else -> Icons.Rounded.CloudQueue
              },
              contentDescription = "Google Drive",
              tint = if (uiState.linkedDriveSyncUri != null) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = if (uiState.linkedDriveSyncUri != null) "Drive ✓" else "Drive",
              style = MaterialTheme.typography.labelSmall,
            )
          }
        }

        IconButton(onClick = onImportPdfs, modifier = Modifier.size(38.dp)) {
          Icon(Icons.Rounded.Add, contentDescription = "Agregar PDFs")
        }
        IconButton(onClick = onImportFolder, modifier = Modifier.size(38.dp)) {
          Icon(Icons.Outlined.FolderOpen, contentDescription = "Importar carpeta")
        }
        Box {
          IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "Más opciones")
          }
          DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
            LibrarySort.entries.forEach { option ->
              DropdownMenuItem(
                text = {
                  Text(
                    text = "Orden: ${option.label}",
                    fontWeight = if (uiState.sort == option) FontWeight.Bold else FontWeight.Normal,
                  )
                },
                onClick = {
                  onSortChange(option)
                  showSortMenu = false
                },
              )
            }
            HorizontalDivider()
            DropdownMenuItem(
              text = { Text(if (uiState.isGridView) "Vista en lista" else "Vista en cuadrícula") },
              leadingIcon = {
                Icon(if (uiState.isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, null)
              },
              onClick = {
                onToggleViewMode()
                showSortMenu = false
              },
            )
            DropdownMenuItem(
              text = { Text(if (effectiveDark) "Tema claro" else "Tema oscuro") },
              leadingIcon = {
                Icon(if (effectiveDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, null)
              },
              onClick = {
                onToggleDarkMode()
                showSortMenu = false
              },
            )
          }
        }
      }

      OutlinedTextField(
        value = uiState.searchQuery,
        onValueChange = onSearchChange,
        placeholder = { Text("Buscar PDFs...", maxLines = 1) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
          if (uiState.searchQuery.isNotEmpty()) {
            IconButton(onClick = { onSearchChange("") }) {
              Icon(Icons.Rounded.Close, contentDescription = "Limpiar búsqueda")
            }
          }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
      )
    }
    return
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 20.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (!isTabletWide) {
      Text(
        text = "LumenPDF",
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    OutlinedTextField(
      value = uiState.searchQuery,
      onValueChange = onSearchChange,
      placeholder = { Text("Buscar PDFs...", maxLines = 1) },
      leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
      trailingIcon = {
        if (uiState.searchQuery.isNotEmpty()) {
          IconButton(onClick = { onSearchChange("") }) {
            Icon(Icons.Rounded.Close, contentDescription = "Limpiar búsqueda")
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.weight(1f),
    )

    // Anki Studio Pill (interactive .apkg / .colpkg flashcards)
    Surface(
      color = MaterialTheme.colorScheme.tertiaryContainer,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .clip(RoundedCornerShape(14.dp))
        .clickable { onOpenAnkiStudio() },
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Layers,
          contentDescription = "Anki Studio",
          tint = MaterialTheme.colorScheme.onTertiaryContainer,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
          text = "Anki",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
      }
    }

    // Direct Wi-Fi LAN Sync & Handoff Pill
    Surface(
      color = if (uiState.lastWifiHost != null) {
        MaterialTheme.colorScheme.primaryContainer
      } else {
        MaterialTheme.colorScheme.surfaceVariant
      },
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .clip(RoundedCornerShape(14.dp))
        .clickable { onOpenWifiSync() },
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      ) {
        Icon(
          imageVector = if (uiState.isSyncingWifi) Icons.Rounded.Sync else Icons.Rounded.Wifi,
          contentDescription = "Wi-Fi Sync directo con PC",
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
          text = if (uiState.isSyncingWifi) "Wi-Fi..." else "Wi-Fi PC",
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }

    // Direct Google Drive Sync Status Pill in Library Toolbar
    Surface(
      color = if (uiState.linkedDriveSyncUri != null) {
        MaterialTheme.colorScheme.secondaryContainer
      } else {
        MaterialTheme.colorScheme.surfaceVariant
      },
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .clip(RoundedCornerShape(14.dp))
        .clickable { onOpenStatsBackup() },
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
      ) {
        Icon(
          imageVector = when {
            uiState.isSyncingDrive -> Icons.Rounded.Sync
            uiState.linkedDriveSyncUri != null -> Icons.Rounded.CloudDone
            else -> Icons.Rounded.CloudQueue
          },
          contentDescription = "Sincronizar Google Drive",
          tint = if (uiState.linkedDriveSyncUri != null) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
          text = when {
            uiState.isSyncingDrive -> "Sync..."
            uiState.linkedDriveSyncUri != null -> "Drive ✓"
            else -> "Drive"
          },
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }

    if (!isTabletWide) {
      IconButton(onClick = onImportPdfs) {
        Icon(Icons.Rounded.Add, contentDescription = "Agregar PDFs")
      }
      IconButton(onClick = onImportFolder) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = "Importar carpeta")
      }
    }

    Box {
      IconButton(onClick = { showSortMenu = true }) {
        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Ordenar")
      }
      DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
        LibrarySort.entries.forEach { option ->
          DropdownMenuItem(
            text = {
              Text(
                text = option.label,
                fontWeight = if (uiState.sort == option) FontWeight.Bold else FontWeight.Normal,
              )
            },
            onClick = {
              onSortChange(option)
              showSortMenu = false
            },
          )
        }
      }
    }

    IconButton(onClick = onToggleViewMode) {
      Icon(
        imageVector = if (uiState.isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
        contentDescription = "Cambiar vista",
      )
    }

    IconButton(onClick = onToggleDarkMode) {
      Icon(
        imageVector = if (effectiveDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
        contentDescription = "Cambiar tema claro/oscuro",
      )
    }
  }
}

@Composable
private fun CompactFilterRow(
  uiState: LibraryUiState,
  onSelectSection: (LibrarySection) -> Unit,
  onSelectCollection: (String) -> Unit,
  onNewCollection: () -> Unit,
) {
  LazyRow(
    contentPadding = PaddingValues(horizontal = 20.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.padding(bottom = 8.dp),
  ) {
    items(LibrarySection.entries) { section ->
      FilterChip(
        selected = uiState.selectedCollectionId == null && uiState.selectedSection == section,
        onClick = { onSelectSection(section) },
        label = { Text(section.label) },
      )
    }
    items(uiState.collections, key = { it.id }) { col ->
      FilterChip(
        selected = uiState.selectedCollectionId == col.id,
        onClick = { onSelectCollection(col.id) },
        label = { Text(col.name) },
        leadingIcon = {
          Box(
            modifier = Modifier
              .size(8.dp)
              .clip(CircleShape)
              .background(Color(col.colorArgb)),
          )
        },
      )
    }
    item {
      FilterChip(
        selected = false,
        onClick = onNewCollection,
        label = { Text("+ Colección") },
      )
    }
  }
}

@Composable
private fun ContinueReadingBanner(
  doc: PdfDocumentRecord,
  thumbnailFile: File,
  onContinue: () -> Unit,
) {
  Card(
    onClick = onContinue,
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      PdfThumbnailImage(
        file = thumbnailFile,
        modifier = Modifier
          .width(68.dp)
          .height(92.dp)
          .clip(RoundedCornerShape(10.dp)),
      )
      Spacer(Modifier.width(16.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "CONTINUAR LEYENDO",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = doc.title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        val pageLabel = if (doc.pageCount > 0) {
          "Página ${doc.currentPage + 1} de ${doc.pageCount}"
        } else {
          "Listo para leer"
        }
        val extraLabel = buildString {
          append(pageLabel)
          if (doc.totalAnnotations > 0) append("  •  ${doc.totalAnnotations} marcas")
          if (doc.bookmarkCount > 0) append("  •  ${doc.bookmarkCount} marcadores")
          if (doc.totalReadSeconds >= 60L) {
            append("  •  ${AnnotationGeometry.formatReadingDuration(doc.totalReadSeconds)}")
          }
        }
        Text(
          text = extraLabel,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
          progress = { doc.progressFraction },
          modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        )
      }
      Spacer(Modifier.width(14.dp))
      FilledTonalButton(
        onClick = onContinue,
        shape = RoundedCornerShape(14.dp),
      ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Abrir")
      }
    }
  }
}

@Composable
private fun PdfGridCard(
  doc: PdfDocumentRecord,
  thumbnailFile: File,
  collectionName: String?,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  onSendToPc: () -> Unit,
  onInspect: () -> Unit,
  onRename: () -> Unit,
  onMove: () -> Unit,
  onDelete: () -> Unit,
) {
  var showMenu by remember { mutableStateOf(false) }

  Card(
    onClick = onClick,
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(0.76f)
          .background(MaterialTheme.colorScheme.surfaceVariant),
      ) {
        PdfThumbnailImage(
          file = thumbnailFile,
          modifier = Modifier.fillMaxSize(),
        )

        Surface(
          color = Color.Black.copy(alpha = 0.45f),
          shape = CircleShape,
          modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(8.dp)
            .size(32.dp)
            .clickable(onClick = onToggleFavorite),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = if (doc.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
              contentDescription = "Favorito",
              tint = if (doc.isFavorite) Color(0xFFFFD54F) else Color.White,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        if (doc.totalAnnotations > 0 || doc.bookmarkCount > 0) {
          Surface(
            color = Color.Black.copy(alpha = 0.62f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
              .align(Alignment.BottomStart)
              .padding(8.dp),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              if (doc.totalAnnotations > 0) {
                Icon(
                  Icons.Rounded.Draw,
                  contentDescription = null,
                  tint = Color(0xFFFFEB3B),
                  modifier = Modifier.size(12.dp),
                )
                Text(
                  text = "${doc.totalAnnotations}",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color.White,
                )
              }
              if (doc.bookmarkCount > 0) {
                Icon(
                  Icons.Outlined.BookmarkBorder,
                  contentDescription = null,
                  tint = Color(0xFF90CAF9),
                  modifier = Modifier.size(12.dp),
                )
                Text(
                  text = "${doc.bookmarkCount}",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color.White,
                )
              }
            }
          }
        }

        LinearProgressIndicator(
          progress = { doc.progressFraction },
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(4.dp),
        )
      }

      Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
          Text(
            text = doc.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Box {
            IconButton(
              onClick = { showMenu = true },
              modifier = Modifier.size(28.dp),
            ) {
              Icon(
                Icons.Rounded.MoreVert,
                contentDescription = "Opciones",
                modifier = Modifier.size(18.dp),
              )
            }
            DocumentOverflowMenu(
              expanded = showMenu,
              isFavorite = doc.isFavorite,
              onDismiss = { showMenu = false },
              onSendToPc = {
                showMenu = false
                onSendToPc()
              },
              onInspect = {
                showMenu = false
                onInspect()
              },
              onToggleFavorite = {
                showMenu = false
                onToggleFavorite()
              },
              onRename = {
                showMenu = false
                onRename()
              },
              onMove = {
                showMenu = false
                onMove()
              },
              onDelete = {
                showMenu = false
                onDelete()
              },
            )
          }
        }

        Spacer(Modifier.height(4.dp))
        val meta = buildString {
          val prefix = if (doc.isMarkdown) "MD • Sec." else "Pág."
          if (doc.pageCount > 0) append("$prefix ${doc.currentPage + 1}/${doc.pageCount}")
          val sizeStr = AnnotationGeometry.formatFileSize(doc.fileSizeBytes)
          if (sizeStr.isNotEmpty()) {
            if (isNotEmpty()) append(" • ")
            append(sizeStr)
          }
        }
        Text(
          text = meta,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!collectionName.isNullOrBlank()) {
          Spacer(Modifier.height(4.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              Icons.Rounded.Folder,
              contentDescription = null,
              modifier = Modifier.size(12.dp),
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = collectionName,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PdfListRow(
  doc: PdfDocumentRecord,
  thumbnailFile: File,
  collectionName: String?,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  onSendToPc: () -> Unit,
  onInspect: () -> Unit,
  onRename: () -> Unit,
  onMove: () -> Unit,
  onDelete: () -> Unit,
) {
  var showMenu by remember { mutableStateOf(false) }

  Card(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      PdfThumbnailImage(
        file = thumbnailFile,
        modifier = Modifier
          .width(50.dp)
          .height(68.dp)
          .clip(RoundedCornerShape(8.dp)),
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = doc.title,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        val subtitle = buildString {
          val prefix = if (doc.isMarkdown) "MD • Sec." else "Pág."
          if (doc.pageCount > 0) append("$prefix ${doc.currentPage + 1} de ${doc.pageCount}")
          val sizeStr = AnnotationGeometry.formatFileSize(doc.fileSizeBytes)
          if (sizeStr.isNotEmpty()) append(" • $sizeStr")
          if (!collectionName.isNullOrBlank()) append(" • $collectionName")
          if (doc.totalAnnotations > 0) append(" • ${doc.totalAnnotations} marcas")
        }
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
          progress = { doc.progressFraction },
          modifier = Modifier
            .fillMaxWidth(0.6f)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp)),
        )
      }
      IconButton(onClick = onToggleFavorite) {
        Icon(
          imageVector = if (doc.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
          contentDescription = "Favorito",
          tint = if (doc.isFavorite) Color(0xFFF5B72F) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Box {
        IconButton(onClick = { showMenu = true }) {
          Icon(Icons.Rounded.MoreVert, contentDescription = "Opciones")
        }
        DocumentOverflowMenu(
          expanded = showMenu,
          isFavorite = doc.isFavorite,
          onDismiss = { showMenu = false },
          onSendToPc = {
            showMenu = false
            onSendToPc()
          },
          onInspect = {
            showMenu = false
            onInspect()
          },
          onToggleFavorite = {
            showMenu = false
            onToggleFavorite()
          },
          onRename = {
            showMenu = false
            onRename()
          },
          onMove = {
            showMenu = false
            onMove()
          },
          onDelete = {
            showMenu = false
            onDelete()
          },
        )
      }
    }
  }
}

@Composable
private fun DocumentOverflowMenu(
  expanded: Boolean,
  isFavorite: Boolean,
  onDismiss: () -> Unit,
  onSendToPc: () -> Unit,
  onInspect: () -> Unit,
  onToggleFavorite: () -> Unit,
  onRename: () -> Unit,
  onMove: () -> Unit,
  onDelete: () -> Unit,
) {
  DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
    DropdownMenuItem(
      text = { Text("Continuar en PC (Wi-Fi)") },
      leadingIcon = { Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.primary) },
      onClick = onSendToPc,
    )
    DropdownMenuItem(
      text = { Text("Detalles del PDF") },
      leadingIcon = { Icon(Icons.Outlined.Info, null) },
      onClick = onInspect,
    )
    DropdownMenuItem(
      text = { Text(if (isFavorite) "Quitar de favoritos" else "Marcar como favorito") },
      leadingIcon = {
        Icon(if (isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder, null)
      },
      onClick = onToggleFavorite,
    )
    DropdownMenuItem(
      text = { Text("Renombrar") },
      leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
      onClick = onRename,
    )
    DropdownMenuItem(
      text = { Text("Mover a colección") },
      leadingIcon = { Icon(Icons.Outlined.Folder, null) },
      onClick = onMove,
    )
    HorizontalDivider()
    DropdownMenuItem(
      text = { Text("Quitar de la biblioteca", color = MaterialTheme.colorScheme.error) },
      leadingIcon = {
        Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error)
      },
      onClick = onDelete,
    )
  }
}

@Composable
private fun WifiSyncDialog(
  uiState: LibraryUiState,
  onDismiss: () -> Unit,
  onDiscoverPeers: () -> Unit,
  onSyncFull: (String, Int, String, Boolean) -> Unit,
  onContinueFromPc: (String, Int, String) -> Unit,
) {
  var hostInput by remember { mutableStateOf(uiState.lastWifiHost.orEmpty()) }
  var portInput by remember { mutableStateOf(uiState.lastWifiPort.toString()) }
  var pinInput by remember { mutableStateOf(uiState.lastWifiPin.orEmpty()) }
  var syncPdfs by remember { mutableStateOf(true) }

  LaunchedEffect(uiState.discoveredWifiPeers) {
    val first = uiState.discoveredWifiPeers.firstOrNull()
    if (first != null && hostInput.isBlank()) {
      hostInput = first.ip
      portInput = first.port.toString()
    }
  }

  val activePeer: WifiPeerInfo? = uiState.discoveredWifiPeers.firstOrNull { it.ip == hostInput.trim() }
    ?: uiState.discoveredWifiPeers.firstOrNull()
  val resolvedPort = portInput.trim().toIntOrNull() ?: WifiSyncClient.DEFAULT_HTTP_PORT
  val canConnect = hostInput.isNotBlank() && pinInput.trim().length >= 4 && !uiState.isSyncingWifi

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Sincronización Wi-Fi con PC")
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        Text(
          text = "Sincronizá PDFs, marcas y continuá leyendo donde quedaste en tu PC sin usar Drive ni internet (misma red Wi-Fi).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Discovered PCs on local Wi-Fi
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("PCs detectadas en tu Wi-Fi", style = MaterialTheme.typography.labelLarge)
              TextButton(onClick = onDiscoverPeers, enabled = !uiState.isDiscoveringWifi) {
                Text(if (uiState.isDiscoveringWifi) "Buscando..." else "Buscar")
              }
            }
            if (uiState.isDiscoveringWifi) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Escaneando red local...", style = MaterialTheme.typography.bodySmall)
              }
            } else if (uiState.discoveredWifiPeers.isEmpty()) {
              Text(
                text = "No se detectó automáticamente todavía. Abrí LumenPDF PC en la misma red o escribí la IP abajo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              uiState.discoveredWifiPeers.forEach { peer ->
                val selected = hostInput.trim() == peer.ip
                Surface(
                  color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                      hostInput = peer.ip
                      portInput = peer.port.toString()
                    },
                ) {
                  Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Icon(Icons.Rounded.Computer, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                      Spacer(Modifier.width(6.dp))
                      Text("${peer.deviceName} (${peer.ip})", style = MaterialTheme.typography.labelLarge)
                    }
                    if (!peer.activeDocTitle.isNullOrBlank()) {
                      Text(
                        text = "Leyendo: ${peer.activeDocTitle} (Pág. ${peer.activeDocPage + 1})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = hostInput,
            onValueChange = { hostInput = it },
            label = { Text("IP de la PC") },
            placeholder = { Text("192.168.1.42") },
            singleLine = true,
            modifier = Modifier.weight(1.4f),
          )
          OutlinedTextField(
            value = pinInput,
            onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(4) },
            label = { Text("PIN (4 díg.)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Transferir también archivos PDF nuevos", style = MaterialTheme.typography.bodySmall)
          Switch(checked = syncPdfs, onCheckedChange = { syncPdfs = it })
        }

        if (activePeer?.activeDocTitle != null) {
          Button(
            onClick = { onContinueFromPc(hostInput.trim(), resolvedPort, pinInput.trim()) },
            enabled = canConnect,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (uiState.isSyncingWifi) "Transfiriendo..." else "Continuar: ${activePeer.activeDocTitle}",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        } else {
          OutlinedButton(
            onClick = { onContinueFromPc(hostInput.trim(), resolvedPort, pinInput.trim()) },
            enabled = canConnect,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Continuar PDF abierto en PC")
          }
        }

        Button(
          onClick = { onSyncFull(hostInput.trim(), resolvedPort, pinInput.trim(), syncPdfs) },
          enabled = canConnect,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(if (uiState.isSyncingWifi) "Sincronizando..." else "Sincronizar biblioteca y PDFs ahora")
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}

@Composable
private fun StatsAndBackupDialog(
  uiState: LibraryUiState,
  onDismiss: () -> Unit,
  onSyncDriveNow: () -> Unit,
  onLinkExistingDrive: () -> Unit,
  onCreateNewDriveFile: () -> Unit,
  onLinkDrivePdfFolder: () -> Unit,
  onUnlinkDrivePdfFolder: () -> Unit,
  onAutoSyncChange: (Boolean) -> Unit,
  onUnlinkDrive: () -> Unit,
  onCheckUpdates: () -> Unit,
  onOpenDownloadUrl: (String) -> Unit,
  onExportBackup: () -> Unit,
  onImportBackup: () -> Unit,
) {
  val stats = uiState.readingStats
  val isDriveLinked = !uiState.linkedDriveSyncUri.isNullOrBlank()
  val hasDrivePdfFolder = !uiState.linkedDrivePdfFolderUri.isNullOrBlank()

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Estadísticas, Drive y Updates") },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()),
      ) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            StatLine("Lectura hoy", AnnotationGeometry.formatReadingDuration(stats.todaySeconds))
            StatLine("Tiempo total leído", AnnotationGeometry.formatReadingDuration(stats.totalSeconds))
            StatLine("Racha activa", if (stats.streakDays == 1) "1 día" else "${stats.streakDays} días")
            StatLine("PDFs / Marcas y notas", "${stats.totalDocuments} / ${stats.totalAnnotations}")
          }
        }

        // Google Drive 1-Tap Bidirectional Sync Section
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = if (isDriveLinked) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (isDriveLinked) {
                  "Google Drive: ${uiState.linkedDriveSyncName ?: "lumen_sync.json"}"
                } else {
                  "Sincronización 1 toque con Google Drive"
                },
                style = MaterialTheme.typography.titleSmall,
              )
            }

            if (isDriveLinked) {
              if (!uiState.lastDriveSyncSummary.isNullOrBlank()) {
                Text(
                  text = "Última sync: ${uiState.lastDriveSyncSummary}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Button(
                onClick = onSyncDriveNow,
                enabled = !uiState.isSyncingDrive,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (uiState.isSyncingDrive) "Sincronizando..." else "Sincronizar con Drive ahora")
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("Auto-sincronizar al abrir y salir", style = MaterialTheme.typography.bodySmall)
                Switch(checked = uiState.autoSyncOnOpen, onCheckedChange = onAutoSyncChange)
              }
              TextButton(onClick = onUnlinkDrive, modifier = Modifier.align(Alignment.End)) {
                Text("Desvincular archivo", color = MaterialTheme.colorScheme.error)
              }
            } else {
              Text(
                text = "Vinculá el mismo archivo lumen_sync.json en tu Google Drive que usa LumenPDF PC para sincronizar marcas, notas y progreso en 1 toque.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Button(onClick = onLinkExistingDrive, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CloudDone, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Elegir lumen_sync.json en Drive")
              }
              OutlinedButton(onClick = onCreateNewDriveFile, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CloudQueue, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Crear lumen_sync.json en Drive")
              }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            // Linked Drive PDFs folder (auto-import new PDFs from Drive!)
            if (hasDrivePdfFolder) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Carpeta PDFs: ${uiState.linkedDrivePdfFolderName ?: "Vinculada"}",
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUnlinkDrivePdfFolder) {
                  Text("Quitar", color = MaterialTheme.colorScheme.error)
                }
              }
            } else {
              OutlinedButton(onClick = onLinkDrivePdfFolder, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Vincular carpeta de PDFs en Drive", style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }

        // In-App GitHub Update Checker Card
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val upd = uiState.updateInfo
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Rounded.SystemUpdateAlt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(
                text = if (upd?.hasUpdate == true) {
                  "¡Nueva versión v${upd.latestVersion} disponible!"
                } else {
                  "LumenPDF v${UpdateChecker.CURRENT_VERSION}"
                },
                style = MaterialTheme.typography.titleSmall,
              )
            }
            if (upd?.hasUpdate == true) {
              Button(
                onClick = { onOpenDownloadUrl(upd.apkDownloadUrl ?: upd.releaseUrl) },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("Descargar APK v${upd.latestVersion}")
              }
            }
            OutlinedButton(onClick = onCheckUpdates, modifier = Modifier.fillMaxWidth()) {
              Text("Buscar actualizaciones en GitHub", style = MaterialTheme.typography.labelMedium)
            }
          }
        }

        // Manual Backup / Restore
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = onExportBackup,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Outlined.Backup, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Exportar", style = MaterialTheme.typography.labelMedium)
          }
          OutlinedButton(
            onClick = onImportBackup,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Importar", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}

@Composable
private fun StatLine(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.labelLarge)
  }
}

@Composable
private fun DocumentDetailsDialog(
  doc: PdfDocumentRecord,
  collectionName: String?,
  onDismiss: () -> Unit,
  onOpen: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(doc.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatLine("Páginas", "${doc.pageCount}")
        StatLine("Progreso", "Pág. ${doc.currentPage + 1} (${(doc.progressFraction * 100).roundToInt()}%)")
        StatLine("Tiempo leído", AnnotationGeometry.formatReadingDuration(doc.totalReadSeconds))
        StatLine("Tamaño", AnnotationGeometry.formatFileSize(doc.fileSizeBytes).ifEmpty { "—" })
        StatLine("Colección", collectionName ?: "Sin colección")
        StatLine("Trazos / Resaltados", "${doc.strokeCount}")
        StatLine("Notas adhesivas", "${doc.noteCount}")
        StatLine("Marcadores", "${doc.bookmarkCount}")
      }
    },
    confirmButton = {
      Button(onClick = onOpen) { Text("Abrir PDF") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}

@Composable
private fun PdfThumbnailImage(
  file: File,
  modifier: Modifier = Modifier,
) {
  val lastModified = remember(file.absolutePath) { if (file.exists()) file.lastModified() else 0L }
  val bitmap: Bitmap? by produceState<Bitmap?>(initialValue = null, key1 = file.absolutePath, key2 = lastModified) {
    value = withContext(Dispatchers.IO) {
      if (file.exists()) runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
      else null
    }
  }

  if (bitmap != null) {
    Image(
      bitmap = bitmap!!.asImageBitmap(),
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = modifier,
    )
  } else {
    Box(
      modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.PictureAsPdf,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
        modifier = Modifier.size(40.dp),
      )
    }
  }
}

@Composable
private fun LibraryEmptyState(
  hasSearch: Boolean,
  onImportPdfs: () -> Unit,
  onImportFolder: () -> Unit,
  onCreateSample: () -> Unit,
) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .padding(32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        modifier = Modifier.size(64.dp),
      )
      Text(
        text = if (hasSearch) "Sin resultados para tu búsqueda" else "Tu biblioteca está lista",
        style = MaterialTheme.typography.headlineSmall,
      )
      Text(
        text = if (hasSearch) {
          "Probá con otro nombre o limpiá el filtro."
        } else {
          "Agregá tus PDFs o una carpeta completa de tu dispositivo para empezar a leer y subrayar con los dedos."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (!hasSearch) {
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Button(onClick = onImportPdfs) {
            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Agregar PDFs")
          }
          OutlinedButton(onClick = onImportFolder) {
            Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Importar carpeta")
          }
        }
        TextButton(onClick = onCreateSample) {
          Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Abrir guía de práctica")
        }
      }
    }
  }
}

@Composable
private fun CreateCollectionDialog(
  onDismiss: () -> Unit,
  onCreate: (String, Int) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var selectedColor by remember { mutableIntStateOf(LumenMarkerPalette.collectionColors.first()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nueva colección") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nombre (ej. Estudio, Libros, Trabajo)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          LumenMarkerPalette.collectionColors.forEach { argb ->
            val isSelected = selectedColor == argb
            Box(
              modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color(argb))
                .border(
                  width = if (isSelected) 3.dp else 1.dp,
                  color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                  shape = CircleShape,
                )
                .clickable { selectedColor = argb },
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onCreate(name, selectedColor) },
        enabled = name.isNotBlank(),
      ) { Text("Crear") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
private fun RenameDocumentDialog(
  currentTitle: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var title by remember { mutableStateOf(currentTitle) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Renombrar PDF") },
    text = {
      OutlinedTextField(
        value = title,
        onValueChange = { title = it },
        label = { Text("Título en la biblioteca") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(title) },
        enabled = title.isNotBlank(),
      ) { Text("Guardar") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
private fun AssignCollectionDialog(
  documentTitle: String,
  currentCollectionId: String?,
  collections: List<PdfCollection>,
  onDismiss: () -> Unit,
  onSelect: (String?) -> Unit,
  onCreateNew: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Mover a colección") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = documentTitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Surface(
          color = if (currentCollectionId == null) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            Color.Transparent
          },
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(null) },
        ) {
          Text(
            text = "Sin colección",
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        collections.forEach { col ->
          Surface(
            color = if (currentCollectionId == col.id) {
              MaterialTheme.colorScheme.primaryContainer
            } else {
              Color.Transparent
            },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onSelect(col.id) },
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(
                modifier = Modifier
                  .size(10.dp)
                  .clip(CircleShape)
                  .background(Color(col.colorArgb)),
              )
              Spacer(Modifier.width(10.dp))
              Text(col.name, style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onCreateNew) { Text("+ Nueva colección") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
    },
  )
}
