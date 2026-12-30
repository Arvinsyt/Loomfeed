package com.arvinsyt.loomfeed.core.model

interface ImageCacheManager {
    suspend fun getArticleImageCacheSizeBytes(): Long

    suspend fun clearArticleImageCache(): Boolean
}
