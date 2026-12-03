package com.lumenpdf.reader

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.lumenpdf.reader.anki.AnkiStudyMode
import com.lumenpdf.reader.ui.anki.AnkiHubScreen
import com.lumenpdf.reader.ui.anki.AnkiHubViewModel
import com.lumenpdf.reader.ui.anki.AnkiStudyScreen
import com.lumenpdf.reader.ui.anki.AnkiStudyViewModel
import com.lumenpdf.reader.ui.library.LibraryScreen
import com.lumenpdf.reader.ui.library.LibraryViewModel
import com.lumenpdf.reader.ui.reader.ReaderScreen
import com.lumenpdf.reader.ui.reader.ReaderViewModel

@Composable
fun LumenNavigation(
  pendingOpenDocId: String?,
  onConsumedPendingOpen: () -> Unit,
  pendingAnkiImportUri: Uri? = null,
  onConsumedPendingAnki: () -> Unit = {},
) {
  val app = LocalContext.current.applicationContext as LumenPdfApp
  val backStack = rememberNavBackStack(LibraryRoute)
  val libraryVm: LibraryViewModel = viewModel(
    factory = LibraryViewModel.factory(
      repository = app.repository,
      preferencesStore = app.preferencesStore,
    ),
  )
  val ankiHubVm: AnkiHubViewModel = viewModel(
    factory = AnkiHubViewModel.factory(repository = app.ankiRepository),
  )

  fun popTopRoute() {
    if (backStack.size > 1) {
      val popped = backStack.removeLastOrNull()
      if (popped is ReaderRoute) {
        libraryVm.syncIfAutoEnabled()
      } else if (popped is AnkiStudyRoute) {
        ankiHubVm.refresh()
      }
    }
  }

  LaunchedEffect(pendingOpenDocId) {
    if (pendingOpenDocId != null) {
      val currentTop = backStack.lastOrNull()
      if (currentTop !is ReaderRoute || currentTop.documentId != pendingOpenDocId) {
        if (currentTop is ReaderRoute) {
          backStack.removeLastOrNull()
        }
        backStack.add(ReaderRoute(pendingOpenDocId))
      }
      onConsumedPendingOpen()
    }
  }

  LaunchedEffect(pendingAnkiImportUri) {
    if (pendingAnkiImportUri != null) {
      if (backStack.lastOrNull() !is AnkiHubRoute) {
        backStack.add(AnkiHubRoute)
      }
    }
  }

  NavDisplay(
    backStack = backStack,
    onBack = { popTopRoute() },
    entryDecorators = listOf(
      rememberSaveableStateHolderNavEntryDecorator(),
      rememberViewModelStoreNavEntryDecorator(),
    ),
    entryProvider = entryProvider {
      entry<LibraryRoute> {
        LibraryScreen(
          viewModel = libraryVm,
          onOpenDocument = { docId ->
            backStack.add(ReaderRoute(docId))
          },
          onOpenAnkiStudio = {
            ankiHubVm.refresh()
            backStack.add(AnkiHubRoute)
          },
        )
      }

      entry<ReaderRoute> { route ->
        val readerVm: ReaderViewModel = viewModel(
          key = "reader_${route.documentId}",
          factory = ReaderViewModel.factory(
            appContext = app,
            documentId = route.documentId,
            repository = app.repository,
            dbHelper = app.databaseHelper,
            preferencesStore = app.preferencesStore,
          ),
        )
        ReaderScreen(
          viewModel = readerVm,
          onNavigateBack = { popTopRoute() },
        )
      }

      entry<AnkiHubRoute> {
        AnkiHubScreen(
          viewModel = ankiHubVm,
          pendingImportUri = pendingAnkiImportUri,
          onConsumedPendingImport = onConsumedPendingAnki,
          onNavigateBack = { popTopRoute() },
          onOpenDeck = { deckId, mode ->
            backStack.add(AnkiStudyRoute(deckId = deckId, initialMode = mode.name))
          },
        )
      }

      entry<AnkiStudyRoute> { route ->
        val mode = runCatching { AnkiStudyMode.valueOf(route.initialMode) }
          .getOrDefault(AnkiStudyMode.SRS)
        val studyVm: AnkiStudyViewModel = viewModel(
          key = "anki_study_${route.deckId}_${route.initialMode}",
          factory = AnkiStudyViewModel.factory(
            deckId = route.deckId,
            initialMode = mode,
            repository = app.ankiRepository,
          ),
        )
        AnkiStudyScreen(
          viewModel = studyVm,
          onNavigateBack = { popTopRoute() },
        )
      }
    },
  )
}
