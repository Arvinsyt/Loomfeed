package com.arvinsyt.loomfeed.core.model

data class OpmlFeedOutline(
    val canonicalUrl: String,
    val title: String,
    val siteUrl: String?,
    val folderName: String?,
)

data class OpmlExportFeed(
    val displayTitle: String,
    val canonicalUrl: String,
    val siteUrl: String?,
)

data class OpmlExportFolder(
    val name: String,
    val feeds: List<OpmlExportFeed>,
)

data class OpmlExportDocument(
    val unfiledFeeds: List<OpmlExportFeed>,
    val folders: List<OpmlExportFolder>,
)

enum class OpmlErrorCode {
    FILE_TOO_LARGE,
    INVALID_FORMAT,
    READ_FAILED,
    WRITE_FAILED,
    NO_ACTIVE_FEEDS,
}

sealed interface OpmlParseResult {
    data class Success(
        val outlines: List<OpmlFeedOutline>,
        val skippedDuplicateCount: Int,
        val invalidCount: Int,
    ) : OpmlParseResult

    data class Failure(
        val code: OpmlErrorCode,
        val detail: String? = null,
    ) : OpmlParseResult
}

sealed interface OpmlImportResult {
    data class Completed(
        val importedCount: Int,
        val skippedDuplicateCount: Int,
        val invalidCount: Int,
        val reattachedDetachedCount: Int,
        val initialSyncStarted: Boolean,
        val importedFeedIds: List<Long>,
    ) : OpmlImportResult

    data class Failure(
        val code: OpmlErrorCode,
        val detail: String? = null,
    ) : OpmlImportResult
}

sealed interface OpmlExportResult {
    data class Exported(
        val feedCount: Int,
        val folderCount: Int,
    ) : OpmlExportResult

    data class Failure(
        val code: OpmlErrorCode,
        val detail: String? = null,
    ) : OpmlExportResult
}

data class OpmlInitialSyncState(
    val totalCount: Int,
    val completedCount: Int,
) {
    val progress: Float
        get() = if (totalCount <= 0) {
            0f
        } else {
            (completedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
        }
}

data class OpmlTransferUiState(
    val isImporting: Boolean = false,
    val importProcessedOutlines: Int = 0,
    val importSummary: OpmlImportResult.Completed? = null,
    val importError: OpmlImportResult.Failure? = null,
    val initialSyncState: OpmlInitialSyncState? = null,
)
