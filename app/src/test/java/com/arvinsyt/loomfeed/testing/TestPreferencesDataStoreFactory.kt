package com.arvinsyt.loomfeed.testing

import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/**
 * Host JVM DataStore backed by OkioStorage so atomic replacements succeed on Windows
 * (where Android's FileStorage falls back to File.renameTo because Build.VERSION.SDK_INT == 0).
 */
fun createTestPreferencesDataStore(
    file: File,
    scope: CoroutineScope,
): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    storage = OkioStorage(
        fileSystem = FileSystem.SYSTEM,
        serializer = PreferencesSerializer,
        producePath = { file.toOkioPath() },
    ),
    scope = scope,
)
