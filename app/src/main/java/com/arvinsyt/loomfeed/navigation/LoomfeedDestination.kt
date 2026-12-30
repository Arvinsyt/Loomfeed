package com.arvinsyt.loomfeed.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlinx.serialization.Serializable

@Serializable
sealed interface LoomfeedDestination : NavKey {

    @Serializable
    data object Feed : LoomfeedDestination

    @Serializable
    data object Starred : LoomfeedDestination

    @Serializable
    data object Subscriptions : LoomfeedDestination

    @Serializable
    data class FolderArticles(val folderId: Long) : LoomfeedDestination

    @Serializable
    data class FeedArticles(val feedId: Long) : LoomfeedDestination

    @Serializable
    data class ArticleReader(
        val initialArticleId: Long,
        val queueSource: ReaderQueueSource,
    ) : LoomfeedDestination

    @Serializable
    data class Search(
        val scope: SearchScope = SearchScope.All,
    ) : LoomfeedDestination

    @Serializable
    data object Settings : LoomfeedDestination
}

internal enum class TopLevelTab(
    val destination: LoomfeedDestination,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val selectedIconRes: Int,
    @param:DrawableRes val unselectedIconRes: Int,
) {
    FEED(
        destination = LoomfeedDestination.Feed,
        labelRes = R.string.nav_feed,
        selectedIconRes = R.drawable.ic_nav_feed_filled,
        unselectedIconRes = R.drawable.ic_nav_feed_outlined,
    ),
    STARRED(
        destination = LoomfeedDestination.Starred,
        labelRes = R.string.nav_starred,
        selectedIconRes = R.drawable.ic_nav_starred_filled,
        unselectedIconRes = R.drawable.ic_nav_starred_outlined,
    ),
    SUBSCRIPTIONS(
        destination = LoomfeedDestination.Subscriptions,
        labelRes = R.string.nav_subscriptions,
        selectedIconRes = R.drawable.ic_nav_subscriptions_filled,
        unselectedIconRes = R.drawable.ic_nav_subscriptions_outlined,
    ),
}
