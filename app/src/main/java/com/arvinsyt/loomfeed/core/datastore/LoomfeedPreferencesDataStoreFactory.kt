package com.arvinsyt.loomfeed.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile

object LoomfeedPreferencesDataStoreFactory {

    private const val STORE_NAME = "loomfeed_user_preferences"

    fun create(context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.applicationContext.preferencesDataStoreFile(STORE_NAME) },
        )
}
