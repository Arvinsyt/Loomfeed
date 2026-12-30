package com.arvinsyt.loomfeed.core.model

data class GalleryImage(
    val imageUrl: String,
    val alt: String? = null,
    val caption: String? = null,
    val linkUrl: String? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val galleryIndex: Int = 0,
)

sealed interface ImageSaveResult {
    data class Saved(val displayName: String) : ImageSaveResult
    data object CacheMiss : ImageSaveResult
    data object Failed : ImageSaveResult
}

sealed interface ImageShareResult {
    data object Launched : ImageShareResult
    data object CacheMiss : ImageShareResult
    data object Failed : ImageShareResult
}

interface ArticleImageExporter {
    suspend fun saveImageToGallery(imageUrl: String): ImageSaveResult
    suspend fun shareImage(imageUrl: String): ImageShareResult
}
