package com.lumenpdf.reader

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute : NavKey

@Serializable
data class ReaderRoute(val documentId: String) : NavKey
