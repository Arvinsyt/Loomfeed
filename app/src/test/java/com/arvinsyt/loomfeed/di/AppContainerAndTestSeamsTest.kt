package com.arvinsyt.loomfeed.di

import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.KxmlPullParserFactory
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.time.Instant

class AppContainerAndTestSeamsTest {

    @Test
    fun testAppContainer_exposesControllableClockDispatchersNetworkAndXmlParser() = runTest {
        val initialInstant = Instant.parse("2026-12-29T04:00:00Z")
        val clock = FakeClock(initialInstant)
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = TestDispatcherProvider(testDispatcher)
        val networkMonitor = FakeNetworkMonitor(initialStatus = NetworkStatus.OFFLINE)
        val xmlParserFactory = KxmlPullParserFactory()

        val container: AppContainer = TestAppContainer(
            clock = clock,
            dispatcherProvider = dispatchers,
            networkMonitor = networkMonitor,
            xmlPullParserFactory = xmlParserFactory,
        )

        // Clock seam: deterministic time and advancing
        assertEquals(initialInstant, container.clock.now())
        clock.advanceByMillis(60_000L)
        assertEquals(Instant.parse("2026-12-29T04:01:00Z"), container.clock.now())

        // DispatcherProvider seam: all dispatchers route to the controlled test dispatcher
        assertSame(testDispatcher, container.dispatcherProvider.main)
        assertSame(testDispatcher, container.dispatcherProvider.io)
        assertSame(testDispatcher, container.dispatcherProvider.default)

        // NetworkMonitor seam: switches across OFFLINE / METERED / UNMETERED
        assertEquals(NetworkStatus.OFFLINE, container.networkMonitor.status.first())
        networkMonitor.setStatus(NetworkStatus.METERED)
        assertEquals(NetworkStatus.METERED, container.networkMonitor.status.first())
        networkMonitor.setStatus(NetworkStatus.UNMETERED)
        assertEquals(NetworkStatus.UNMETERED, container.networkMonitor.status.first())

        // XmlPullParserFactory seam: pure JVM kxml2 parses XML without Android framework
        val parser = container.xmlPullParserFactory.create()
        parser.setInput(StringReader("<feed><title>Loomfeed</title></feed>"))
        var parsedTitle: String? = null
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name == "title") {
                parsedTitle = parser.nextText()
            }
            eventType = parser.next()
        }
        assertEquals("Loomfeed", parsedTitle)
    }
}
