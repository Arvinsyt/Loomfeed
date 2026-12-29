package com.arvinsyt.loomfeed.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.arvinsyt.loomfeed.BuildConfig
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.datastore.LoomfeedPreferencesDataStoreFactory
import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.SystemClock
import com.arvinsyt.loomfeed.core.network.ConnectivityNetworkMonitor
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import okhttp3.OkHttpClient

interface AppContainer {
    val clock: Clock
    val dispatcherProvider: DispatcherProvider
    val networkMonitor: NetworkMonitor
    val xmlPullParserFactory: XmlPullParserFactory
    val httpClient: OkHttpClient
    val coilHttpClient: OkHttpClient
    val preferencesDataStore: DataStore<Preferences>
}

class DefaultAppContainer(
    context: Context,
    override val clock: Clock = SystemClock(),
    override val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) : AppContainer {

    private val appContext = context.applicationContext

    override val networkMonitor: NetworkMonitor by lazy {
        ConnectivityNetworkMonitor(appContext)
    }

    override val xmlPullParserFactory: XmlPullParserFactory by lazy {
        AndroidXmlPullParserFactory()
    }

    override val httpClient: OkHttpClient by lazy {
        LoomfeedHttpClientFactory.createBaseClient(BuildConfig.VERSION_NAME)
    }

    override val coilHttpClient: OkHttpClient by lazy {
        LoomfeedHttpClientFactory.createCoilClient(httpClient)
    }

    override val preferencesDataStore: DataStore<Preferences> by lazy {
        LoomfeedPreferencesDataStoreFactory.create(appContext, dispatcherProvider)
    }

    val database: LoomfeedDatabase by lazy {
        LoomfeedDatabase.create(appContext, dispatcherProvider)
    }
}
