package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.network.LoomfeedHttpClientFactory
import com.arvinsyt.loomfeed.feature.reader.ArticleBodyBlockView
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.FileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class DualImageCacheAndMeteredPolicyTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dualDiskCaches_clearingArticleCachePreservesFaviconCacheAndUsesUncachedOkHttp() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cacheRoot = File(context.cacheDir, "test_dual_image_cache").apply {
            deleteRecursively()
            mkdirs()
        }
        val baseHttpClient = LoomfeedHttpClientFactory.createBaseClient("test")
        val coilHttpClient = LoomfeedHttpClientFactory.createCoilClient(baseHttpClient)
        assertNull("Coil OkHttp client must not attach an OkHttp Cache", coilHttpClient.cache)
        assertEquals(baseHttpClient.connectionPool, coilHttpClient.connectionPool)

        val articleLoader = LoomfeedImageLoaders.createArticleImageLoader(
            context = context,
            coilHttpClient = coilHttpClient,
            cacheRootDir = cacheRoot,
        )
        val faviconLoader = LoomfeedImageLoaders.createFaviconImageLoader(
            context = context,
            coilHttpClient = coilHttpClient,
            cacheRootDir = cacheRoot,
        )
        val cacheManager = CoilImageCacheManager(
            articleImageLoaderProvider = { articleLoader },
            dispatcherProvider = DefaultDispatcherProvider(),
        )

        val articleKey = "https://cdn.example.invalid/article-photo.png"
        val faviconKey = "https://cdn.example.invalid/favicon.png"
        val articlePayload = ByteArray(4_096) { 0x42 }
        val faviconPayload = ByteArray(512) { 0x24 }

        try {
            val articleDisk = checkNotNull(articleLoader.diskCache)
            val faviconDisk = checkNotNull(faviconLoader.diskCache)
            assertEquals(
                LoomfeedImageLoaders.MAX_FAVICON_CACHE_BYTES,
                faviconDisk.maxSize,
            )

            articleDisk.openEditor(articleKey)!!.let { editor ->
                FileSystem.SYSTEM.write(editor.data) { write(articlePayload) }
                editor.commit()
            }
            faviconDisk.openEditor(faviconKey)!!.let { editor ->
                FileSystem.SYSTEM.write(editor.data) { write(faviconPayload) }
                editor.commit()
            }

            assertTrue(cacheManager.getArticleImageCacheSizeBytes() >= articlePayload.size.toLong())
            assertNotNull(articleDisk.openSnapshot(articleKey)?.also { it.close() })
            assertNotNull(faviconDisk.openSnapshot(faviconKey)?.also { it.close() })

            // Clearing article image cache removes main cache only and preserves favicon_cache intact
            assertTrue(cacheManager.clearArticleImageCache())
            assertEquals(0L, cacheManager.getArticleImageCacheSizeBytes())
            assertNull(articleDisk.openSnapshot(articleKey))
            faviconDisk.openSnapshot(faviconKey).use { snapshot ->
                assertNotNull("Favicon cache entry must survive main cache clear", snapshot)
                val restored = FileSystem.SYSTEM.read(snapshot!!.data) { readByteArray() }
                assertEquals(faviconPayload.size, restored.size)
            }
        } finally {
            articleLoader.shutdown()
            faviconLoader.shutdown()
            cacheRoot.deleteRecursively()
        }
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun meteredWifiOnlyPolicy_exemptsFaviconCollapsesThumbnailAndAllowsSingleImageBodyBypass() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cacheRoot = File(context.cacheDir, "test_metered_policy").apply {
            deleteRecursively()
            mkdirs()
        }
        val requestedPaths = CopyOnWriteArrayList<String>()
        val stubHttpClient = LoomfeedHttpClientFactory.createCoilClient(
            LoomfeedHttpClientFactory.createBaseClient("test"),
        ).newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                requestedPaths += request.url.encodedPath
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .body(ONE_BY_ONE_PNG.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()

        val articleLoader = LoomfeedImageLoaders.createArticleImageLoader(
            context = context,
            coilHttpClient = stubHttpClient,
            cacheRootDir = cacheRoot,
        )
        val faviconLoader = LoomfeedImageLoaders.createFaviconImageLoader(
            context = context,
            coilHttpClient = stubHttpClient,
            cacheRootDir = cacheRoot,
        )

        val previousLoader = SingletonImageLoader.get(context)
        SingletonImageLoader.setUnsafe(articleLoader)
        try {
            val meteredPolicy = ImageLoadingPolicy(
                loadImagesWifiOnly = true,
                networkStatus = NetworkStatus.METERED,
            )
            val cardArticle = ArticleListItem(
                id = 1L,
                feedId = 10L,
                feedDisplayTitle = "计量测试源",
                feedFaviconUrl = "https://img.example.invalid/favicon.png",
                canonicalLink = "https://img.example.invalid/post/1",
                title = "计量网络测试文章",
                summary = "摘要正文",
                coverImageUrl = "https://img.example.invalid/thumb.png",
                effectiveDateEpochMillis = 1_767_000_000_000L,
                isRead = false,
                isStarred = false,
            )
            val bodyImage = ArticleBodyBlock.ImageBlock(
                imageUrl = "https://img.example.invalid/body-photo.png",
                alt = "架构示意图",
                caption = "图注说明",
                widthPx = 800,
                heightPx = 450,
                galleryIndex = 0,
            )

            composeRule.setContent {
                LoomfeedTheme(useDynamicColor = false) {
                    CompositionLocalProvider(
                        LocalImageLoadingPolicy provides meteredPolicy,
                        LocalFaviconImageLoader provides faviconLoader,
                    ) {
                        Column {
                            ArticleCard(
                                article = cardArticle,
                                nowEpochMillis = 1_767_000_060_000L,
                                onClick = {},
                            )
                            ArticleBodyBlockView(
                                block = bodyImage,
                                bodyTextStyle = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                                onOpenLink = {},
                                onOpenFootnote = {},
                                onCodeCopied = {},
                                onOpenComplexTable = {},
                                onOpenImage = {},
                                onLongPressImage = {},
                            )
                        }
                    }
                }
            }

            // Wait until favicon loads over network and metered body image placeholder card renders
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                requestedPaths.contains("/favicon.png")
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithText("当前为计量网络，点击单张加载此图片").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("图注说明").assertIsDisplayed()

            // Neither uncached list thumbnail nor uncached body image touched the network
            assertTrue("Favicon must be exempt from metered block", requestedPaths.contains("/favicon.png"))
            assertTrue("Uncached list thumbnail must not hit network", !requestedPaths.contains("/thumb.png"))
            assertTrue("Uncached body image must not hit network before tap", !requestedPaths.contains("/body-photo.png"))

            // Tap the placeholder card to bypass metered block for that single image
            composeRule.onNodeWithText("当前为计量网络，点击单张加载此图片").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                requestedPaths.contains("/body-photo.png")
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithContentDescription("架构示意图").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            assertTrue("Thumbnail must still remain blocked on metered network", !requestedPaths.contains("/thumb.png"))
        } finally {
            SingletonImageLoader.setUnsafe(previousLoader)
            articleLoader.shutdown()
            faviconLoader.shutdown()
            cacheRoot.deleteRecursively()
        }
    }

    private companion object {
        // Minimal valid 1x1 transparent PNG
        val ONE_BY_ONE_PNG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
            0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
            0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x0D, 0x0A, 0x2D, 0xB4.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
        )
    }
}
