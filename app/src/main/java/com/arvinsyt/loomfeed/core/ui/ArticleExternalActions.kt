package com.arvinsyt.loomfeed.core.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.arvinsyt.loomfeed.R

fun interface ArticleLinkOpener {
    fun openLink(url: String)
}

@Composable
fun rememberArticleLinkOpener(
    preferCustomTabs: Boolean = true,
): ArticleLinkOpener {
    val context = LocalContext.current
    val toolbarColor = MaterialTheme.colorScheme.surface.toArgb()
    return remember(context, toolbarColor, preferCustomTabs) {
        ArticleLinkOpener { url ->
            openExternalLink(
                context = context,
                url = url,
                toolbarColor = toolbarColor,
                preferCustomTabs = preferCustomTabs,
            )
        }
    }
}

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
    ).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    runCatching {
        context.startActivity(chooser)
    }
}

fun openArticleInBrowser(
    context: Context,
    url: String,
    toolbarColor: Int,
    preferCustomTabs: Boolean = true,
) {
    openExternalLink(
        context = context,
        url = url,
        toolbarColor = toolbarColor,
        preferCustomTabs = preferCustomTabs,
    )
}

fun openExternalLink(
    context: Context,
    url: String,
    toolbarColor: Int,
    preferCustomTabs: Boolean = true,
): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    val uri = runCatching { trimmed.toUri() }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false

    if (scheme == "mailto") {
        val mailIntent = Intent(Intent.ACTION_SENDTO, uri).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching { context.startActivity(mailIntent) }.isSuccess
    }

    if (scheme != "http" && scheme != "https") return false

    if (preferCustomTabs) {
        val customTabsPackage = runCatching {
            CustomTabsClient.getPackageName(context, null)
        }.getOrNull()
        if (customTabsPackage != null) {
            val launchedCustomTab = runCatching {
                val colorSchemeParams = CustomTabColorSchemeParams.Builder()
                    .setToolbarColor(toolbarColor)
                    .build()
                val customTabsIntent = CustomTabsIntent.Builder()
                    .setDefaultColorSchemeParams(colorSchemeParams)
                    .setShowTitle(true)
                    .setUrlBarHidingEnabled(true)
                    .build()
                customTabsIntent.intent.setPackage(customTabsPackage)
                if (context !is Activity) {
                    customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                customTabsIntent.launchUrl(context, uri)
            }.isSuccess
            if (launchedCustomTab) return true
        }
    }

    val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching { context.startActivity(browserIntent) }.isSuccess
}
