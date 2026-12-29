package com.arvinsyt.loomfeed.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

object LoomfeedPreferencesDataStoreFactory {

    private const val STORE_NAME = "loomfeed_user_preferences"

    fun create(
        context: Context,
        dispatcherProvider: DispatcherProvider,
    ): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(dispatcherProvider.io + SupervisorJob()),
            produceFile = { context.applicationContext.preferencesDataStoreFile(STORE_NAME) },
        )
}
