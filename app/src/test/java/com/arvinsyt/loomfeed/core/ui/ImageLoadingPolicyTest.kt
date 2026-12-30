package com.arvinsyt.loomfeed.core.ui

import coil3.request.CachePolicy
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageLoadingPolicyTest {

    @Test
    fun meteredWithWifiOnlyEnabled_blocksArticleImagesUnlessBypassedAndAlwaysExemptsFavicons() {
        val meteredWifiOnly = ImageLoadingPolicy(
            loadImagesWifiOnly = true,
            networkStatus = NetworkStatus.METERED,
        )

        assertTrue(meteredWifiOnly.shouldBlockRemoteArticleImages)
        assertEquals(CachePolicy.DISABLED, meteredWifiOnly.networkPolicyForArticleImage(bypassMeteredBlock = false))
        assertEquals(CachePolicy.ENABLED, meteredWifiOnly.networkPolicyForArticleImage(bypassMeteredBlock = true))
        assertEquals(CachePolicy.ENABLED, meteredWifiOnly.networkPolicyForFavicon())
    }

    @Test
    fun unmeteredOrWifiOnlyDisabled_allowsArticleImagesNormally() {
        val unmetered = ImageLoadingPolicy(
            loadImagesWifiOnly = true,
            networkStatus = NetworkStatus.UNMETERED,
        )
        val meteredAllowed = ImageLoadingPolicy(
            loadImagesWifiOnly = false,
            networkStatus = NetworkStatus.METERED,
        )
        val offline = ImageLoadingPolicy(
            loadImagesWifiOnly = true,
            networkStatus = NetworkStatus.OFFLINE,
        )

        assertFalse(unmetered.shouldBlockRemoteArticleImages)
        assertEquals(CachePolicy.ENABLED, unmetered.networkPolicyForArticleImage())

        assertFalse(meteredAllowed.shouldBlockRemoteArticleImages)
        assertEquals(CachePolicy.ENABLED, meteredAllowed.networkPolicyForArticleImage())

        assertFalse(offline.shouldBlockRemoteArticleImages)
        assertEquals(CachePolicy.ENABLED, offline.networkPolicyForArticleImage())
    }

    @Test
    fun formatStorageSizeBytes_formatsBytesKbMbAndGbCleanly() {
        assertEquals("0 B", formatStorageSizeBytes(0L))
        assertEquals("0 B", formatStorageSizeBytes(-10L))
        assertEquals("512 B", formatStorageSizeBytes(512L))
        assertEquals("1.0 KB", formatStorageSizeBytes(1_024L))
        assertEquals("1.5 KB", formatStorageSizeBytes(1_536L))
        assertEquals("2.5 MB", formatStorageSizeBytes(2_621_440L))
        assertEquals("1.25 GB", formatStorageSizeBytes(1_342_177_280L))
    }
}
