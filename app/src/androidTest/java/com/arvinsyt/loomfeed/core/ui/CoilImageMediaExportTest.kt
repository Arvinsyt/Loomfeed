package com.arvinsyt.loomfeed.core.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.disk.DiskCache
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DefaultDispatcherProvider
import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class CoilImageMediaExportTest {

    @Test
    fun exporter_readsRawBytesFromCoilDiskCacheAndSharesViaFileProviderWithoutRecompression() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cacheDir = File(context.cacheDir, "test_coil_raw_export").apply {
            deleteRecursively()
            mkdirs()
        }
        val diskCache = DiskCache.Builder()
            .directory(cacheDir.toOkioPath())
            .maxSizeBytes(4L * 1024L * 1024L)
            .build()
        val imageLoader = ImageLoader.Builder(context)
            .diskCache { diskCache }
            .build()

        // Valid PNG signature + distinct sentinel bytes proving zero re-encoding occurs
        val rawPngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x52, 0x41, 0x57, 0x5F, 0x4C, 0x4F, 0x4F, 0x4D,
        )
        val imageUrl = "https://offline.example.invalid/media?id=42"

        val editor = diskCache.openEditor(imageUrl)
        assertNotNull(editor)
        FileSystem.SYSTEM.write(editor!!.data) {
            write(rawPngBytes)
        }
        editor.commit()

        var savedName: String? = null
        var savedMime: String? = null
        var savedBytes: ByteArray? = null
        val gallerySink = GalleryImageSink { displayName, mimeType, openInput ->
            savedName = displayName
            savedMime = mimeType
            savedBytes = openInput().use { it.readBytes() }
            true
        }

        var launchedChooserIntent: Intent? = null
        val dispatchers = DefaultDispatcherProvider()
        val shareLauncher = FileProviderShareImageLauncher(
            context = context,
            dispatcherProvider = dispatchers,
            startChooser = { intent ->
                launchedChooserIntent = intent
                true
            },
        )
        val fixedClock = object : Clock {
            override fun now(): Instant = Instant.parse("2026-12-30T10:20:30.500Z")
        }
        val exporter = RawByteArticleImageExporter(
            cachedImageFileStore = CoilDiskCacheImageFileStore(
                imageLoaderProvider = { imageLoader },
                dispatcherProvider = dispatchers,
            ),
            galleryImageSink = gallerySink,
            shareImageLauncher = shareLauncher,
            clock = fixedClock,
            dispatcherProvider = dispatchers,
        )

        try {
            // 1. Save reads exact raw bytes straight from Coil DiskCache
            val saveResult = exporter.saveImageToGallery(imageUrl)
            assertTrue(saveResult is ImageSaveResult.Saved)
            assertEquals("loomfeed-20261230-102030-500.png", savedName)
            assertEquals("image/png", savedMime)
            assertArrayEquals(rawPngBytes, savedBytes)

            // 2. Share copies exact raw bytes to cacheDir/shared_images and produces valid FileProvider URI
            val shareResult = exporter.shareImage(imageUrl)
            assertEquals(ImageShareResult.Launched, shareResult)
            val chooser = launchedChooserIntent
            assertNotNull(chooser)
            assertEquals(Intent.ACTION_CHOOSER, chooser!!.action)
            val sendIntent = getParcelableExtraCompat(chooser, Intent.EXTRA_INTENT, Intent::class.java)
            assertNotNull(sendIntent)
            assertEquals(Intent.ACTION_SEND, sendIntent!!.action)
            assertEquals("image/png", sendIntent.type)
            assertTrue(sendIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

            val sharedUri = getParcelableExtraCompat(sendIntent, Intent.EXTRA_STREAM, Uri::class.java)
            assertNotNull(sharedUri)
            assertEquals("content", sharedUri!!.scheme)
            assertEquals("${context.packageName}.fileprovider", sharedUri.authority)
            val bytesFromFileProvider = context.contentResolver.openInputStream(sharedUri)!!.use { it.readBytes() }
            assertArrayEquals(rawPngBytes, bytesFromFileProvider)

            // 3. Uncached image returns CacheMiss without network access
            assertEquals(ImageSaveResult.CacheMiss, exporter.saveImageToGallery("https://offline.example.invalid/miss"))
            assertEquals(ImageShareResult.CacheMiss, exporter.shareImage("https://offline.example.invalid/miss"))
        } finally {
            imageLoader.shutdown()
            cacheDir.deleteRecursively()
        }
    }

    @Suppress("DEPRECATION")
    private fun <T> getParcelableExtraCompat(
        intent: Intent,
        name: String,
        clazz: Class<T>,
    ): T? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(name, clazz)
    } else {
        clazz.cast(intent.getParcelableExtra(name))
    }
}
