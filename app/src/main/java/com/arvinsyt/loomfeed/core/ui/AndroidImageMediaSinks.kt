package com.arvinsyt.loomfeed.core.ui

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import coil3.ImageLoader
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

class CoilDiskCacheImageFileStore(
    private val imageLoaderProvider: () -> ImageLoader,
    private val dispatcherProvider: DispatcherProvider,
) : CachedImageFileStore {

    override suspend fun <R> useCachedFile(
        imageUrl: String,
        block: suspend (file: File) -> R,
    ): R? = withContext(dispatcherProvider.io) {
        val diskCache = imageLoaderProvider().diskCache ?: return@withContext null
        diskCache.openSnapshot(imageUrl)?.use { snapshot ->
            block(snapshot.data.toFile())
        }
    }
}

class MediaStoreGalleryImageSink(
    context: Context,
    private val dispatcherProvider: DispatcherProvider,
) : GalleryImageSink {

    private val appContext = context.applicationContext

    override suspend fun saveRawStream(
        displayName: String,
        mimeType: String,
        openInput: () -> InputStream,
    ): Boolean = withContext(dispatcherProvider.io) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(displayName, mimeType, openInput)
        } else {
            saveViaLegacyPicturesDir(displayName, mimeType, openInput)
        }
    }

    private fun saveViaMediaStore(
        displayName: String,
        mimeType: String,
        openInput: () -> InputStream,
    ): Boolean {
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GALLERY_ALBUM_DIR")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            val out = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("Unable to open MediaStore output stream")
            out.use { output ->
                openInput().use { input ->
                    input.copyTo(output)
                }
            }
            val finalizeValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, finalizeValues, null, null)
            true
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacyPicturesDir(
        displayName: String,
        mimeType: String,
        openInput: () -> InputStream,
    ): Boolean {
        val picturesRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val albumDir = File(picturesRoot, GALLERY_ALBUM_DIR)
        if (!albumDir.exists() && !albumDir.mkdirs()) {
            return false
        }
        val targetFile = File(albumDir, displayName)
        return try {
            targetFile.outputStream().use { output ->
                openInput().use { input ->
                    input.copyTo(output)
                }
            }
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null,
            )
            true
        } catch (_: Exception) {
            runCatching { targetFile.delete() }
            false
        }
    }

    private companion object {
        const val GALLERY_ALBUM_DIR = "Loomfeed"
    }
}

class FileProviderShareImageLauncher(
    private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
    private val authority: String = "${context.packageName}.fileprovider",
    private val startChooser: (Intent) -> Boolean = { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    },
) : ShareImageLauncher {

    override suspend fun shareRawFile(
        fileName: String,
        mimeType: String,
        sourceFile: File,
    ): Boolean {
        val preparedUri = withContext(dispatcherProvider.io) {
            prepareSharedImageUri(
                fileName = fileName,
                sourceFile = sourceFile,
            )
        } ?: return false

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, preparedUri)
            clipData = ClipData.newUri(context.contentResolver, fileName, preparedUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.action_share_image),
        ).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return withContext(dispatcherProvider.main) {
            startChooser(chooser)
        }
    }

    private fun prepareSharedImageUri(
        fileName: String,
        sourceFile: File,
    ): Uri? {
        val sharedDir = File(context.cacheDir, SHARED_IMAGES_DIR)
        if (!sharedDir.exists() && !sharedDir.mkdirs()) {
            return null
        }
        pruneOldSharedFiles(sharedDir)
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "loomfeed-image.jpg" }
        val destination = File(sharedDir, safeName)
        sourceFile.inputStream().use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return FileProvider.getUriForFile(context, authority, destination)
    }

    private fun pruneOldSharedFiles(sharedDir: File) {
        val existing = sharedDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }
            ?: return
        if (existing.size <= MAX_RETAINED_SHARED_FILES) return
        existing.drop(MAX_RETAINED_SHARED_FILES).forEach { stale ->
            runCatching { stale.delete() }
        }
    }

    private companion object {
        const val SHARED_IMAGES_DIR = "shared_images"
        const val MAX_RETAINED_SHARED_FILES = 8
    }
}
