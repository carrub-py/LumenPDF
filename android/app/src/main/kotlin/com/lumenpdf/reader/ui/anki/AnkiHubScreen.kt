package com.lumenpdf.reader.ui.anki

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumenpdf.reader.anki.AnkiBrowseStatus
import com.lumenpdf.reader.anki.AnkiDeckSummary
import com.lumenpdf.reader.anki.AnkiImportStage
import com.lumenpdf.reader.anki.AnkiStudyMode
import com.lumenpdf.reader.anki.AnkiStudyStats
import com.lumenpdf.reader.anki.AnkiTemplateEngine

@Composable
fun AnkiHubScreen(
  viewModel: AnkiHubViewModel,
  pendingImportUri: Uri? = null,
  onConsumedPendingImport: () -> Unit = {},
  onNavigateBack: () -> Unit,
  onOpenDeck: (deckId: String, mode: AnkiStudyMode) -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var showCreateDialog by remember { mutableStateOf(false) }
  var showBrowserDialog by remember { mutableStateOf(false) }
  var deckToDelete by remember { mutableStateOf<AnkiDeckSummary?>(null) }
  var deckToReset by remember { mutableStateOf<AnkiDeckSummary?>(null) }

  // Accept */* because Android file pickers often report .apkg / .colpkg as application/octet-stream
  val packagePicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenMultipleDocuments(),
  ) { uris ->
    if (uris.isNotEmpty()) {
      viewModel.importPackages(uris)
    }
  }

  LaunchedEffect(pendingImportUri) {
    if (pendingImportUri != null) {
      viewModel.importPackages(listOf(pendingImportUri))
      onConsumedPendingImport()
    }
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearSnackbar()
    }
  }

  val filteredDecks = remember(uiState.decks, uiState.searchQuery) {
    val q = uiState.searchQuery.trim().lowercase()
    if (q.isEmpty()) uiState.decks
    else uiState.decks.filter {
      it.name.lowercase().contains(q) || it.sourceFileName.lowercase().contains(q)
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .statusBarsPadding()
        .navigationBarsPadding(),
    ) {
      val columns = when {
        maxWidth >= 960.dp -> 3
        maxWidth >= 600.dp -> 2
        else -> 1
      }

      Column(modifier = Modifier.fillMaxSize()) {
        // Top Header Bar
        Surface(
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 2.dp,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(onClick = onNavigateBack) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver a Biblioteca PDF")
            }
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                  Icons.Rounded.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  "Anki Studio",
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.ExtraBold,
                )
              }
              Text(
                "Importá .apkg / .colpkg de cualquier tamaño",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            IconButton(
              onClick = {
                viewModel.openBrowser(null)
                showBrowserDialog = true
              },
              enabled = uiState.decks.isNotEmpty(),
            ) {
              Icon(Icons.Rounded.Search, contentDescription = "Explorar tarjetas")
            }
            IconButton(onClick = { showCreateDialog = true }) {
              Icon(Icons.Rounded.Add, contentDescription = "Nueva tarjeta")
            }
            Button(
              onClick = { packagePicker.launch(arrayOf("*/*")) },
              enabled = !uiState.isImporting,
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
              Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Importar", maxLines = 1)
            }
          }
        }

        // Main Scrollable Content
        LazyVerticalGrid(
          columns = GridCells.Fixed(columns),
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          // Live Streaming Import Progress Banner
          uiState.importProgress?.let { prog ->
            item(span = { GridItemSpan(columns) }) {
              val borderColor = when (prog.stage) {
                AnkiImportStage.DONE -> Color(0xFF4CD98C)
                AnkiImportStage.ERROR -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
              }
              Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, borderColor.copy(alpha = 0.6f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
              ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      prog.fileName,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f),
                    )
                    Text(
                      "${prog.percent}%",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.ExtraBold,
                      color = borderColor,
                    )
                  }
                  Text(
                    prog.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  LinearProgressIndicator(
                    progress = { (prog.percent / 100f).coerceIn(0.03f, 1f) },
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(7.dp)
                      .clip(RoundedCornerShape(99.dp)),
                  )
                }
              }
            }
          }

          // Stats & 90-day Heatmap
          uiState.stats?.takeIf { it.totalCards > 0 }?.let { stats ->
            item(span = { GridItemSpan(columns) }) {
              AnkiStatsDashboardCard(stats = stats)
            }
          }

          // Deck search bar
          if (uiState.decks.isNotEmpty()) {
            item(span = { GridItemSpan(columns) }) {
              OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("Filtrar mazos…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                  if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                      Icon(Icons.Rounded.Close, contentDescription = "Limpiar")
                    }
                  }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }

          // Empty State Dropzone
          if (uiState.decks.isEmpty() && !uiState.isLoading) {
            item(span = { GridItemSpan(columns) }) {
              Card(
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable(enabled = !uiState.isImporting) { packagePicker.launch(arrayOf("*/*")) },
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 38.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    modifier = Modifier.size(68.dp),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(
                        Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp),
                      )
                    }
                  }
                  Text(
                    "Importá tu primer mazo Anki",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    "Seleccioná cualquier archivo .apkg o .colpkg (incluso mazos gigantes de medicina con miles de imágenes y audios). Se procesa en streaming sin llenar la RAM.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                      onClick = { packagePicker.launch(arrayOf("*/*")) },
                      enabled = !uiState.isImporting,
                    ) {
                      Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("Elegir .apkg / .colpkg")
                    }
                    OutlinedButton(onClick = { showCreateDialog = true }) {
                      Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Crear tarjeta")
                    }
                  }
                }
              }
            }
          } else {
            items(filteredDecks, key = { it.id }) { deck ->
              AnkiDeckCard(
                deck = deck,
                onStudy = { onOpenDeck(deck.id, AnkiStudyMode.SRS) },
                onQuiz = { onOpenDeck(deck.id, AnkiStudyMode.QUIZ) },
                onCram = { onOpenDeck(deck.id, AnkiStudyMode.CRAM) },
                onBrowse = {
                  viewModel.openBrowser(deck.id)
                  showBrowserDialog = true
                },
                onReset = { deckToReset = deck },
                onDelete = { deckToDelete = deck },
              )
            }
          }
        }
      }
    }
  }

  // Create Manual Card Dialog
  if (showCreateDialog) {
    CreateAnkiCardDialog(
      defaultDeckName = uiState.decks.firstOrNull()?.name ?: "Mis Flashcards Lumen",
      onDismiss = { showCreateDialog = false },
      onSave = { deckName, front, back, tags, isCloze ->
        viewModel.createManualCard(deckName, front, back, tags, isCloze)
        showCreateDialog = false
      },
    )
  }

  // Card Browser Dialog
  if (showBrowserDialog) {
    AnkiCardBrowserDialog(
      uiState = uiState,
      onQueryChange = { viewModel.loadBrowsePage(query = it, offset = 0) },
      onStatusChange = { viewModel.loadBrowsePage(status = it, offset = 0) },
      onPageChange = { viewModel.loadBrowsePage(offset = it) },
      onToggleFlag = viewModel::toggleBrowseCardFlag,
      onToggleSuspend = viewModel::toggleBrowseCardSuspend,
      onDeleteCard = viewModel::deleteBrowseCard,
      onDismiss = { showBrowserDialog = false },
    )
  }

  deckToReset?.let { deck ->
    AlertDialog(
      onDismissRequest = { deckToReset = null },
      title = { Text("Reiniciar progreso") },
      text = { Text("¿Volver todas las tarjetas de \"${deck.name}\" a estado Nueva?") },
      confirmButton = {
        Button(onClick = {
          viewModel.resetDeck(deck)
          deckToReset = null
        }) { Text("Reiniciar") }
      },
      dismissButton = {
        TextButton(onClick = { deckToReset = null }) { Text("Cancelar") }
      },
    )
  }

  deckToDelete?.let { deck ->
    AlertDialog(
      onDismissRequest = { deckToDelete = null },
      title = { Text("Eliminar mazo") },
      text = { Text("¿Eliminar \"${deck.name}\" y sus ${deck.totalCards} tarjetas (y multimedia asociada)?") },
      confirmButton = {
        Button(onClick = {
          viewModel.deleteDeck(deck)
          deckToDelete = null
        }) { Text("Eliminar") }
      },
      dismissButton = {
        TextButton(onClick = { deckToDelete = null }) { Text("Cancelar") }
      },
    )
  }
}

@Composable
private fun AnkiStatsDashboardCard(stats: AnkiStudyStats) {
  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item { KpiPill("Pendientes", stats.dueToday.toString(), Color(0xFFF5BA4B)) }
        item { KpiPill("Hoy", stats.studiedToday.toString(), Color(0xFF7DA6FF)) }
        item { KpiPill("Precisión", if (stats.studiedToday > 0) "${stats.accuracyPercent}%" else "—", Color(0xFF4CD98C)) }
        item { KpiPill("Racha", "${stats.streakDays}d 🔥", Color(0xFFFF9B54)) }
        item { KpiPill("Tarjetas", stats.totalCards.toString(), MaterialTheme.colorScheme.onSurface) }
      }

      // 60-day compact activity heatmap (3 rows x 20 cols)
      val recent60 = stats.heatmap.takeLast(60)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Actividad (60 días)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
          Text(
            "Maduras: ${stats.matureCards} · Nuevas: ${stats.newCards}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        recent60.chunked(20).forEach { row ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            row.forEach { day ->
              val alpha = when {
                day.count == 0 -> 0.08f
                day.count < 10 -> 0.30f
                day.count < 30 -> 0.55f
                day.count < 60 -> 0.78f
                else -> 1f
              }
              val cellColor = if (day.count == 0) {
                MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
              } else {
                Color(0xFF4CD98C).copy(alpha = alpha)
              }
              Box(
                modifier = Modifier
                  .weight(1f)
                  .aspectRatio(1.3f)
                  .clip(RoundedCornerShape(3.dp))
                  .background(cellColor),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun KpiPill(label: String, value: String, valueColor: Color) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.Start,
    ) {
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = valueColor)
    }
  }
}

@Composable
private fun AnkiDeckCard(
  deck: AnkiDeckSummary,
  onStudy: () -> Unit,
  onQuiz: () -> Unit,
  onCram: () -> Unit,
  onBrowse: () -> Unit,
  onReset: () -> Unit,
  onDelete: () -> Unit,
) {
  var menuOpen by remember { mutableStateOf(false) }
  val dueNow = deck.reviewDueCount + deck.learningCount

  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          if (!deck.parentName.isNullOrBlank()) {
            Text(
              deck.parentName,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.secondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            deck.shortName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Surface(
            shape = RoundedCornerShape(99.dp),
            color = Color(0xFF4CD98C).copy(alpha = 0.16f),
          ) {
            Text(
              "${deck.masteryPercent}%",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.ExtraBold,
              color = Color(0xFF4CD98C),
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
          Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
              Icon(Icons.Rounded.MoreVert, contentDescription = "Opciones del mazo", modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
              DropdownMenuItem(
                text = { Text("Repaso libre (sin alterar SRS)") },
                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                onClick = {
                  menuOpen = false
                  onCram()
                },
              )
              DropdownMenuItem(
                text = { Text("Explorar tarjetas") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                onClick = {
                  menuOpen = false
                  onBrowse()
                },
              )
              DropdownMenuItem(
                text = { Text("Reiniciar progreso") },
                leadingIcon = { Icon(Icons.Rounded.Layers, contentDescription = null) },
                onClick = {
                  menuOpen = false
                  onReset()
                },
              )
              DropdownMenuItem(
                text = { Text("Eliminar mazo", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                  menuOpen = false
                  onDelete()
                },
              )
            }
          }
        }
      }

      LinearProgressIndicator(
        progress = { (deck.masteryPercent / 100f).coerceIn(0f, 1f) },
        modifier = Modifier
          .fillMaxWidth()
          .height(5.dp)
          .clip(RoundedCornerShape(99.dp)),
      )

      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DeckStatChip("${deck.newCount} nuevas", Color(0xFF7DA6FF))
        DeckStatChip("${deck.learningCount} aprend.", Color(0xFFF5BA4B))
        DeckStatChip("$dueNow repasar", Color(0xFF4CD98C))
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          "${deck.totalCards} tarjetas",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (deck.mediaCount > 0) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
              "${deck.mediaCount} media",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(onClick = onStudy, modifier = Modifier.weight(1f)) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("Estudiar")
        }
        FilledTonalButton(onClick = onQuiz) {
          Icon(Icons.Rounded.Quiz, contentDescription = null, modifier = Modifier.size(17.dp))
          Spacer(Modifier.width(4.dp))
          Text("Quiz")
        }
      }
    }
  }
}

@Composable
private fun DeckStatChip(text: String, tint: Color) {
  Surface(
    shape = RoundedCornerShape(99.dp),
    color = tint.copy(alpha = 0.16f),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Bold,
      color = tint,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    )
  }
}

@Composable
private fun CreateAnkiCardDialog(
  defaultDeckName: String,
  onDismiss: () -> Unit,
  onSave: (deckName: String, front: String, back: String, tags: String, isCloze: Boolean) -> Unit,
) {
  var deckName by remember { mutableStateOf(defaultDeckName) }
  var front by remember { mutableStateOf("") }
  var back by remember { mutableStateOf("") }
  var tags by remember { mutableStateOf("") }
  var isCloze by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nueva tarjeta Anki") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = deckName,
          onValueChange = { deckName = it },
          label = { Text("Mazo destino") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.clickable { isCloze = !isCloze },
        ) {
          Checkbox(checked = isCloze, onCheckedChange = { isCloze = it })
          Text("Usar huecos Cloze ({{c1::texto}})", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
          value = front,
          onValueChange = { front = it },
          label = { Text(if (isCloze) "Texto con huecos Cloze" else "Frente (pregunta)") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = back,
          onValueChange = { back = it },
          label = { Text(if (isCloze) "Nota extra (opcional)" else "Dorso (respuesta)") },
          minLines = 2,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = tags,
          onValueChange = { tags = it },
          label = { Text("Etiquetas (opcional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(deckName, front, back, tags, isCloze) },
        enabled = front.isNotBlank(),
      ) { Text("Guardar") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
    },
  )
}

@Composable
private fun AnkiCardBrowserDialog(
  uiState: AnkiHubUiState,
  onQueryChange: (String) -> Unit,
  onStatusChange: (AnkiBrowseStatus) -> Unit,
  onPageChange: (Int) -> Unit,
  onToggleFlag: (String) -> Unit,
  onToggleSuspend: (String) -> Unit,
  onDeleteCard: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val result = uiState.browseResult
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxSize()
        .padding(14.dp),
      shape = RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 6.dp,
    ) {
      Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column {
            Text("Explorador de tarjetas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
              "${result?.total ?: 0} resultados en SQLite",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Cerrar")
          }
        }

        OutlinedTextField(
          value = uiState.browseQuery,
          onValueChange = onQueryChange,
          placeholder = { Text("Buscar concepto o etiqueta…") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(AnkiBrowseStatus.entries) { st ->
            FilterChip(
              selected = uiState.browseStatus == st,
              onClick = { onStatusChange(st) },
              label = { Text(st.label) },
            )
          }
        }

        LazyColumn(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val cards = result?.cards.orEmpty()
          if (cards.isEmpty()) {
            item {
              Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                  if (uiState.browseLoading) "Buscando…" else "No se encontraron tarjetas.",
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          } else {
            items(cards, key = { it.id }) { card ->
              val rendered = remember(card.id, card.ord) { AnkiTemplateEngine.renderCard(card) }
              Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(rendered.plainFrontPreview, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                  Text(rendered.plainBackPreview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      "${card.deckName.substringAfterLast("::")} · ${card.state.name}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.secondary,
                    )
                    Row {
                      IconButton(onClick = { onToggleFlag(card.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                          Icons.Rounded.Flag,
                          contentDescription = "Marcar",
                          tint = if (card.flagged) Color(0xFFF5BA4B) else MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.size(16.dp),
                        )
                      }
                      IconButton(onClick = { onToggleSuspend(card.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                          Icons.Rounded.PauseCircle,
                          contentDescription = "Suspender",
                          tint = if (card.suspended) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.size(16.dp),
                        )
                      }
                      IconButton(onClick = { onDeleteCard(card.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                          Icons.Rounded.Delete,
                          contentDescription = "Eliminar",
                          tint = MaterialTheme.colorScheme.error,
                          modifier = Modifier.size(16.dp),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }

        if (result != null && result.total > result.limit) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = { onPageChange((result.offset - result.limit).coerceAtLeast(0)) },
              enabled = result.offset > 0,
            ) { Text("Anterior") }
            Text(
              "${result.offset + 1}–${minOf(result.offset + result.limit, result.total)} de ${result.total}",
              style = MaterialTheme.typography.labelMedium,
            )
            OutlinedButton(
              onClick = { onPageChange(result.offset + result.limit) },
              enabled = result.offset + result.limit < result.total,
            ) { Text("Siguiente") }
          }
        }
      }
    }
  }
}
