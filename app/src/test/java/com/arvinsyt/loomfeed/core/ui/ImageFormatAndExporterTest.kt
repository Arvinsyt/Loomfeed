package com.arvinsyt.loomfeed.core.ui

import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ImageFormatAndExporterTest {

    @Test
    fun sniff_detectsPngJpegGifWebpAndAvifFromMagicBytes() {
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        assertEquals(DetectedImageFormat("image/png", "png"), ImageFormatSniffer.sniff(pngHeader))

        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(DetectedImageFormat("image/jpeg", "jpg"), ImageFormatSniffer.sniff(jpegHeader))

        val gifHeader = "GIF89a\u0001\u0000\u0001\u0000".encodeToByteArray()
        assertEquals(DetectedImageFormat("image/gif", "gif"), ImageFormatSniffer.sniff(gifHeader))

        val webpHeader = "RIFF\u0024\u0000\u0000\u0000WEBP".encodeToByteArray()
        assertEquals(DetectedImageFormat("image/webp", "webp"), ImageFormatSniffer.sniff(webpHeader))

        val avifHeader = byteArrayOf(0, 0, 0, 0x1C) + "ftypavif".encodeToByteArray()
        assertEquals(DetectedImageFormat("image/avif", "avif"), ImageFormatSniffer.sniff(avifHeader))

        // Unknown bytes fall back to URL extension
        assertEquals(
            DetectedImageFormat("image/png", "png"),
            ImageFormatSniffer.sniff(byteArrayOf(1, 2, 3, 4), fallbackUrl = "https://cdn.example.com/a/photo.png?w=800"),
        )
    }

    @Test
    fun rawByteExporter_savesAndSharesExactCachedBytesWithoutReencodingAndHandlesCacheMiss() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tempDir = Files.createTempDirectory("loomfeed-exporter-test").toFile().apply { deleteOnExit() }
        val rawGifBytes = "GIF89a".encodeToByteArray() + byteArrayOf(1, 0, 1, 0, 0x80.toByte(), 0, 0, 0x3B)
        val cachedFile = File(tempDir, "cached_entry").apply {
            writeBytes(rawGifBytes)
            deleteOnExit()
        }

        val store = object : CachedImageFileStore {
            override suspend fun <R> useCachedFile(
                imageUrl: String,
                block: suspend (file: File) -> R,
            ): R? = if (imageUrl == "https://cdn.example.com/anim?id=99") block(cachedFile) else null
        }

        var savedName: String? = null
        var savedMime: String? = null
        var savedBytes: ByteArray? = null
        val gallerySink = GalleryImageSink { displayName, mimeType, openInput ->
            savedName = displayName
            savedMime = mimeType
            savedBytes = openInput().use { it.readBytes() }
            true
        }

        var sharedName: String? = null
        var sharedMime: String? = null
        var sharedBytes: ByteArray? = null
        val shareLauncher = ShareImageLauncher { fileName, mimeType, sourceFile ->
            sharedName = fileName
            sharedMime = mimeType
            sharedBytes = sourceFile.readBytes()
            true
        }

        val exporter = RawByteArticleImageExporter(
            cachedImageFileStore = store,
            galleryImageSink = gallerySink,
            shareImageLauncher = shareLauncher,
            clock = FakeClock(Instant.parse("2026-12-30T08:15:30.250Z")),
            dispatcherProvider = TestDispatcherProvider(dispatcher),
        )

        // Save hit: exact raw GIF bytes streamed without recompression, sniffing real GIF mime/extension despite extensionless URL
        val saveResult = exporter.saveImageToGallery("https://cdn.example.com/anim?id=99")
        assertTrue(saveResult is ImageSaveResult.Saved)
        assertEquals("image/gif", savedMime)
        assertEquals("loomfeed-20261230-081530-250.gif", savedName)
        assertArrayEquals(rawGifBytes, savedBytes)

        // Share hit: exact raw GIF bytes handed to FileProvider share launcher
        val shareResult = exporter.shareImage("https://cdn.example.com/anim?id=99")
        assertEquals(ImageShareResult.Launched, shareResult)
        assertEquals("image/gif", sharedMime)
        assertEquals("loomfeed-20261230-081530-250.gif", sharedName)
        assertArrayEquals(rawGifBytes, sharedBytes)

        // Cache miss: returns CacheMiss without network retry
        assertEquals(ImageSaveResult.CacheMiss, exporter.saveImageToGallery("https://cdn.example.com/uncached.jpg"))
        assertEquals(ImageShareResult.CacheMiss, exporter.shareImage("https://cdn.example.com/uncached.jpg"))
    }
}
