package com.arvinsyt.loomfeed.core.model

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
