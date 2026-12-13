package com.lumenpdf.reader

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute : NavKey

@Serializable
data class ReaderRoute(val documentId: String) : NavKey

@Serializable
data class MarkdownReaderRoute(val documentId: String) : NavKey

@Serializable
data object AnkiHubRoute : NavKey

@Serializable
data class AnkiStudyRoute(val deckId: String, val initialMode: String = "SRS") : NavKey
