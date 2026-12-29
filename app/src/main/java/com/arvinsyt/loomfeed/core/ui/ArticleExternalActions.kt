package com.arvinsyt.loomfeed.core.ui

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import com.arvinsyt.loomfeed.R

fun shareArticle(
    context: Context,
    title: String,
    canonicalLink: String?,
) {
    val shareText = if (!canonicalLink.isNullOrBlank()) {
        "$title\n$canonicalLink"
    } else {
        title
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    val chooser = Intent.createChooser(
        sendIntent,
        context.getString(R.string.action_share_article),
    )
    runCatching {
        context.startActivity(chooser)
    }
}

fun openArticleInBrowser(
    context: Context,
    url: String,
    toolbarColor: Int,
) {
    val uri = runCatching { url.trim().toUri() }.getOrNull() ?: return
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return

    val launchedCustomTab = runCatching {
        val colorSchemeParams = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(toolbarColor)
            .build()
        val customTabsIntent = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(colorSchemeParams)
            .setShowTitle(true)
            .build()
        customTabsIntent.launchUrl(context, uri)
    }.isSuccess

    if (!launchedCustomTab) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}
