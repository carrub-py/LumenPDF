package com.lumenpdf.reader.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumenpdf.reader.model.AnnotatedPageSummary
import com.lumenpdf.reader.model.PdfBookmark
import com.lumenpdf.reader.model.TocItem
import com.lumenpdf.reader.pdf.PdfRenderEngine
import com.lumenpdf.reader.ui.theme.LumenMarkerPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderOverviewSheet(
  engine: PdfRenderEngine?,
  pageCount: Int,
  currentPage: Int,
  tocItems: List<TocItem>,
  tocLoading: Boolean,
  bookmarks: List<PdfBookmark>,
  annotatedSummaries: List<AnnotatedPageSummary>,
  onJumpToPage: (Int) -> Unit,
  onRenameBookmark: (Int, String) -> Unit,
  onDeleteBookmark: (Int) -> Unit,
  onShareNotesSummary: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by remember { mutableIntStateOf(0) }
  var selectedColorFilter by remember { mutableStateOf<Int?>(null) }
  var bookmarkToEdit by remember { mutableStateOf<PdfBookmark?>(null) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .height(550.dp),
    ) {
      PrimaryTabRow(selectedTabIndex = selectedTab) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          text = { Text("Páginas ($pageCount)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          icon = { Icon(Icons.Rounded.GridView, null, modifier = Modifier.size(18.dp)) },
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = { Text("Índice (${tocItems.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          icon = { Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, null, modifier = Modifier.size(18.dp)) },
        )
        Tab(
          selected = selectedTab == 2,
          onClick = { selectedTab = 2 },
          text = { Text("Marcas (${bookmarks.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          icon = { Icon(Icons.Rounded.Bookmark, null, modifier = Modifier.size(18.dp)) },
        )
        Tab(
          selected = selectedTab == 3,
          onClick = { selectedTab = 3 },
          text = { Text("Notas (${annotatedSummaries.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
          icon = { Icon(Icons.Rounded.Draw, null, modifier = Modifier.size(18.dp)) },
        )
      }

      when (selectedTab) {
        // Tab 0: Visual Page Thumbnails
        0 -> {
          LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 118.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
          ) {
            items(pageCount) { index ->
              val isCurrent = index == currentPage
              val hasMarks = annotatedSummaries.any { it.pageIndex == index }
              val isBookmarked = bookmarks.any { it.pageIndex == index }
              PageThumbnailCell(
                engine = engine,
                pageIndex = index,
                isCurrent = isCurrent,
                hasMarks = hasMarks,
                isBookmarked = isBookmarked,
                onClick = {
                  onJumpToPage(index)
                  onDismiss()
                },
              )
            }
          }
        }

        // Tab 1: Automatic PDF Table of Contents / Chapters
        1 -> {
          when {
            tocLoading -> {
              EmptySheetMessage("Analizando el índice de capítulos del PDF...")
            }
            tocItems.isEmpty() -> {
              EmptySheetMessage(
                "Este PDF no incluye un índice de capítulos integrado.\nPodés usar la pestaña Páginas, Marcadores o la lupa de Búsqueda de texto.",
              )
            }
            else -> {
              LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
              ) {
                items(tocItems) { item ->
                  val isCurrentChapter = item.pageIndex == currentPage
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrentChapter) {
                      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(start = (item.depth * 18).dp)
                      .clip(RoundedCornerShape(12.dp))
                      .clickable {
                        onJumpToPage(item.pageIndex)
                        onDismiss()
                      },
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = item.title,
                        style = if (item.depth == 0) {
                          MaterialTheme.typography.titleSmall
                        } else {
                          MaterialTheme.typography.bodyMedium
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                      )
                      Spacer(Modifier.width(12.dp))
                      Text(
                        text = "Pág. ${item.pageIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // Tab 2: Bookmarks (with rename & delete!)
        2 -> {
          if (bookmarks.isEmpty()) {
            EmptySheetMessage(
              "Todavía no guardaste marcadores.\nTocá el ícono de marcador en la barra superior para guardar tu página actual.",
            )
          } else {
            LazyColumn(
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxSize(),
            ) {
              items(bookmarks, key = { it.id }) { bm ->
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                      onJumpToPage(bm.pageIndex)
                      onDismiss()
                    },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(
                      Icons.Rounded.Bookmark,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(bm.label, style = MaterialTheme.typography.titleSmall)
                      Text(
                        "Página ${bm.pageIndex + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    IconButton(onClick = { bookmarkToEdit = bm }) {
                      Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Renombrar marcador",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    IconButton(onClick = { onDeleteBookmark(bm.pageIndex) }) {
                      Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Quitar marcador",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // Tab 3: Annotations (with Color Filter + Export Study Summary!)
        3 -> {
          Column(modifier = Modifier.fillMaxSize()) {
            // Color filter strip + Export summary button
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                  .weight(1f)
                  .horizontalScroll(rememberScrollState()),
              ) {
                FilterChip(
                  selected = selectedColorFilter == null,
                  onClick = { selectedColorFilter = null },
                  label = { Text("Todos") },
                )
                LumenMarkerPalette.colors.forEach { opt ->
                  val isSelected = selectedColorFilter == opt.argb
                  Box(
                    modifier = Modifier
                      .size(28.dp)
                      .clip(CircleShape)
                      .background(opt.color)
                      .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.25f),
                        shape = CircleShape,
                      )
                      .clickable {
                        selectedColorFilter = if (isSelected) null else opt.argb
                      },
                  )
                }
              }
              Spacer(Modifier.width(8.dp))
              FilledTonalButton(
                onClick = onShareNotesSummary,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Icon(Icons.Outlined.Share, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Resumen", style = MaterialTheme.typography.labelMedium)
              }
            }

            val filtered = if (selectedColorFilter == null) {
              annotatedSummaries
            } else {
              annotatedSummaries.filter { it.previewColors.contains(selectedColorFilter) }
            }

            if (filtered.isEmpty()) {
              EmptySheetMessage(
                if (selectedColorFilter == null) {
                  "Todavía no hay resaltados ni notas en este PDF.\nUsá la barra flotante de colores para marcar con los dedos."
                } else {
                  "No hay páginas con marcas de ese color."
                },
              )
            } else {
              LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
              ) {
                items(filtered, key = { it.pageIndex }) { summary ->
                  Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                      .fillMaxWidth()
                      .clip(RoundedCornerShape(12.dp))
                      .clickable {
                        onJumpToPage(summary.pageIndex)
                        onDismiss()
                      },
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          "Página ${summary.pageIndex + 1}",
                          style = MaterialTheme.typography.titleSmall,
                        )
                        val detail = buildString {
                          if (summary.strokeCount > 0) append("${summary.strokeCount} trazos")
                          if (summary.noteCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append("${summary.noteCount} notas")
                          }
                        }
                        Text(
                          detail,
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!summary.firstNoteSnippet.isNullOrBlank()) {
                          Spacer(Modifier.height(4.dp))
                          Text(
                            text = "\"${summary.firstNoteSnippet}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                          )
                        }
                      }
                      Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        summary.previewColors.forEach { argb ->
                          Box(
                            modifier = Modifier
                              .size(14.dp)
                              .clip(CircleShape)
                              .background(Color(argb)),
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  bookmarkToEdit?.let { bm ->
    var label by remember(bm.id) { mutableStateOf(bm.label) }
    AlertDialog(
      onDismissRequest = { bookmarkToEdit = null },
      title = { Text("Nombre del marcador (Pág. ${bm.pageIndex + 1})") },
      text = {
        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text("Ej. Capítulo 3, Fórmulas clave") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onRenameBookmark(bm.pageIndex, label)
            bookmarkToEdit = null
          },
          enabled = label.isNotBlank(),
        ) { Text("Guardar") }
      },
      dismissButton = {
        TextButton(onClick = { bookmarkToEdit = null }) { Text("Cancelar") }
      },
    )
  }
}

@Composable
private fun PageThumbnailCell(
  engine: PdfRenderEngine?,
  pageIndex: Int,
  isCurrent: Boolean,
  hasMarks: Boolean,
  isBookmarked: Boolean,
  onClick: () -> Unit,
) {
  var thumb by remember(engine, pageIndex) { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(engine, pageIndex) {
    thumb = engine?.renderThumbnail(pageIndex, maxWidthPx = 200)
  }

  Surface(
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(
      width = if (isCurrent) 2.5.dp else 1.dp,
      color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
    ),
    color = MaterialTheme.colorScheme.surfaceVariant,
    modifier = Modifier
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(0.75f)
          .background(Color.White),
      ) {
        val bmp = thumb
        if (bmp != null && !bmp.isRecycled) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Página ${pageIndex + 1}",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }
        if (isBookmarked) {
          Icon(
            Icons.Rounded.Bookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(4.dp)
              .size(18.dp),
          )
        }
        if (hasMarks) {
          Box(
            modifier = Modifier
              .align(Alignment.BottomEnd)
              .padding(6.dp)
              .size(10.dp)
              .clip(CircleShape)
              .background(Color(0xFFFFD600)),
          )
        }
      }
      Text(
        text = "${pageIndex + 1}",
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(vertical = 5.dp),
      )
    }
  }
}

@Composable
private fun EmptySheetMessage(text: String) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .padding(32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
