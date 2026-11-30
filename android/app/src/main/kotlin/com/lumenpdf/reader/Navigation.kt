package com.lumenpdf.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.lumenpdf.reader.ui.library.LibraryScreen
import com.lumenpdf.reader.ui.library.LibraryViewModel
import com.lumenpdf.reader.ui.reader.ReaderScreen
import com.lumenpdf.reader.ui.reader.ReaderViewModel

@Composable
fun LumenNavigation(
  pendingOpenDocId: String?,
  onConsumedPendingOpen: () -> Unit,
) {
  val app = LocalContext.current.applicationContext as LumenPdfApp
  val backStack = rememberNavBackStack(LibraryRoute)
  val libraryVm: LibraryViewModel = viewModel(
    factory = LibraryViewModel.factory(
      repository = app.repository,
      preferencesStore = app.preferencesStore,
    ),
  )

  fun exitReaderToLibrary() {
    if (backStack.size > 1) {
      val popped = backStack.removeLastOrNull()
      if (popped is ReaderRoute) {
        libraryVm.syncIfAutoEnabled()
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

  NavDisplay(
    backStack = backStack,
    onBack = { exitReaderToLibrary() },
    entryProvider = entryProvider {
      entry<LibraryRoute> {
        LibraryScreen(
          viewModel = libraryVm,
          onOpenDocument = { docId ->
            backStack.add(ReaderRoute(docId))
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
          onNavigateBack = { exitReaderToLibrary() },
        )
      }
    },
  )
}
