package com.lumenpdf.reader

import android.app.Application
import com.lumenpdf.reader.data.LumenDatabaseHelper
import com.lumenpdf.reader.data.LumenRepository
import com.lumenpdf.reader.data.ReaderPreferencesStore

class LumenPdfApp : Application() {

  lateinit var databaseHelper: LumenDatabaseHelper
    private set

  lateinit var repository: LumenRepository
    private set

  lateinit var preferencesStore: ReaderPreferencesStore
    private set

  override fun onCreate() {
    super.onCreate()
    databaseHelper = LumenDatabaseHelper(this)
    repository = LumenRepository(this, databaseHelper)
    preferencesStore = ReaderPreferencesStore(this)
  }
}
