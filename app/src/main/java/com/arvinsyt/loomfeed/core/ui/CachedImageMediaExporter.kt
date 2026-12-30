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

    override suspend fun saveImageToGallery(imageUrl: String): ImageSaveResult {
        val normalizedUrl = imageUrl.trim()
        if (normalizedUrl.isEmpty()) return ImageSaveResult.CacheMiss

        return withContext(dispatcherProvider.io) {
            try {
                cachedImageFileStore.useCachedFile(normalizedUrl) { cachedFile ->
                    if (!cachedFile.isFile || cachedFile.length() <= 0L) {
                        return@useCachedFile ImageSaveResult.CacheMiss
                    }
                    val format = sniffFileFormat(cachedFile, normalizedUrl)
                    val displayName = ImageFormatSniffer.buildExportFileName(
                        instant = clock.now(),
                        extension = format.extension,
                    )
                    val saved = galleryImageSink.saveRawStream(
                        displayName = displayName,
                        mimeType = format.mimeType,
                        openInput = { cachedFile.inputStream() },
                    )
                    if (saved) ImageSaveResult.Saved(displayName) else ImageSaveResult.Failed
                } ?: ImageSaveResult.CacheMiss
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                ImageSaveResult.Failed
            }
        }
    }

    override suspend fun shareImage(imageUrl: String): ImageShareResult {
        val normalizedUrl = imageUrl.trim()
        if (normalizedUrl.isEmpty()) return ImageShareResult.CacheMiss

        return withContext(dispatcherProvider.io) {
            try {
                cachedImageFileStore.useCachedFile(normalizedUrl) { cachedFile ->
                    if (!cachedFile.isFile || cachedFile.length() <= 0L) {
                        return@useCachedFile ImageShareResult.CacheMiss
                    }
                    val format = sniffFileFormat(cachedFile, normalizedUrl)
                    val fileName = ImageFormatSniffer.buildExportFileName(
                        instant = clock.now(),
                        extension = format.extension,
                    )
                    val launched = shareImageLauncher.shareRawFile(
                        fileName = fileName,
                        mimeType = format.mimeType,
                        sourceFile = cachedFile,
                    )
                    if (launched) ImageShareResult.Launched else ImageShareResult.Failed
                } ?: ImageShareResult.CacheMiss
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                ImageShareResult.Failed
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
