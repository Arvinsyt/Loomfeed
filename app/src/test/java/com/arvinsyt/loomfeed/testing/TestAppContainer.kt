package com.arvinsyt.loomfeed.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import com.arvinsyt.loomfeed.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files

class TestAppContainer(
    override val clock: Clock = FakeClock(),
    override val dispatcherProvider: DispatcherProvider = TestDispatcherProvider(),
    override val networkMonitor: NetworkMonitor = FakeNetworkMonitor(),
    override val xmlPullParserFactory: XmlPullParserFactory = KxmlPullParserFactory(),
    override val httpClient: OkHttpClient = LoomfeedHttpClientFactory.createBaseClient("test"),
    override val coilHttpClient: OkHttpClient = LoomfeedHttpClientFactory.createCoilClient(httpClient),
    preferencesFile: File? = null,
) : AppContainer {

    override val preferencesDataStore: DataStore<Preferences> by lazy {
        val targetFile = preferencesFile ?: Files.createTempDirectory("loomfeed-test-ds")
            .resolve("user_preferences.preferences_pb")
            .toFile()
            .apply { deleteOnExit() }
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(dispatcherProvider.io + SupervisorJob()),
            produceFile = { targetFile },
        )
    }
}
