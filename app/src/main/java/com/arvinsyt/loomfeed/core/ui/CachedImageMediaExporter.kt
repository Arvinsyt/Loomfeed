package com.arvinsyt.loomfeed.core.ui

import com.arvinsyt.loomfeed.core.model.ArticleImageExporter
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

interface CachedImageFileStore {
    suspend fun <R> useCachedFile(
        imageUrl: String,
        block: suspend (file: File) -> R,
    ): R?
}

fun interface GalleryImageSink {
    suspend fun saveRawStream(
        displayName: String,
        mimeType: String,
        openInput: () -> InputStream,
    ): Boolean
}

fun interface ShareImageLauncher {
    suspend fun shareRawFile(
        fileName: String,
        mimeType: String,
        sourceFile: File,
    ): Boolean
}

class RawByteArticleImageExporter(
    private val cachedImageFileStore: CachedImageFileStore,
    private val galleryImageSink: GalleryImageSink,
    private val shareImageLauncher: ShareImageLauncher,
    private val clock: Clock,
    private val dispatcherProvider: DispatcherProvider,
) : ArticleImageExporter {

    override suspend fun saveImageToGallery(imageUrl: String): ImageSaveResult =
        exportCachedImage(
            imageUrl = imageUrl,
            onCacheMiss = ImageSaveResult.CacheMiss,
            onFailure = ImageSaveResult.Failed,
        ) { cachedFile, displayName, mimeType ->
            val saved = galleryImageSink.saveRawStream(
                displayName = displayName,
                mimeType = mimeType,
                openInput = { cachedFile.inputStream() },
            )
            if (saved) ImageSaveResult.Saved(displayName) else ImageSaveResult.Failed
        }

    override suspend fun shareImage(imageUrl: String): ImageShareResult =
        exportCachedImage(
            imageUrl = imageUrl,
            onCacheMiss = ImageShareResult.CacheMiss,
            onFailure = ImageShareResult.Failed,
        ) { cachedFile, fileName, mimeType ->
            val launched = shareImageLauncher.shareRawFile(
                fileName = fileName,
                mimeType = mimeType,
                sourceFile = cachedFile,
            )
            if (launched) ImageShareResult.Launched else ImageShareResult.Failed
        }

    private suspend fun <R> exportCachedImage(
        imageUrl: String,
        onCacheMiss: R,
        onFailure: R,
        action: suspend (cachedFile: File, fileName: String, mimeType: String) -> R,
    ): R {
        val normalizedUrl = imageUrl.trim()
        if (normalizedUrl.isEmpty()) return onCacheMiss

        return withContext(dispatcherProvider.io) {
            try {
                cachedImageFileStore.useCachedFile(normalizedUrl) { cachedFile ->
                    if (!cachedFile.isFile || cachedFile.length() <= 0L) {
                        return@useCachedFile onCacheMiss
                    }
                    val format = sniffFileFormat(cachedFile, normalizedUrl)
                    val fileName = ImageFormatSniffer.buildExportFileName(
                        instant = clock.now(),
                        extension = format.extension,
                    )
                    action(cachedFile, fileName, format.mimeType)
                } ?: onCacheMiss
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFailure
            }
        }
    }

    private fun sniffFileFormat(
        file: File,
        fallbackUrl: String,
    ): DetectedImageFormat {
        val header = ByteArray(16)
        val bytesRead = file.inputStream().use { input ->
            input.read(header)
        }.coerceAtLeast(0)
        val slice = if (bytesRead == header.size) header else header.copyOf(bytesRead)
        return ImageFormatSniffer.sniff(slice, fallbackUrl)
    }
}
