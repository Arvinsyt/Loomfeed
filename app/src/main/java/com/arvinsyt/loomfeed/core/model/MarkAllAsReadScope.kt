package com.arvinsyt.loomfeed.core.model

sealed interface MarkAllAsReadScope {
    data object All : MarkAllAsReadScope
    data class Folder(val folderId: Long) : MarkAllAsReadScope
    data class Feed(val feedId: Long) : MarkAllAsReadScope
}
