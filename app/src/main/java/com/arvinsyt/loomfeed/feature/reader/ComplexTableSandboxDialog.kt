package com.arvinsyt.loomfeed.feature.reader

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import java.io.ByteArrayInputStream
import java.util.Locale

@SuppressLint("SetJavaScriptEnabled")
internal fun configureSandboxedTableWebView(webView: WebView) {
    val settings = webView.settings
    settings.javaScriptEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.domStorageEnabled = false
    settings.javaScriptCanOpenWindowsAutomatically = false
    settings.setSupportMultipleWindows(false)
    settings.loadsImagesAutomatically = false
    settings.blockNetworkLoads = true
    settings.blockNetworkImage = true
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.cacheMode = WebSettings.LOAD_NO_CACHE
    settings.setSupportZoom(true)
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = false

    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
    }

    runCatching {
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
    }
}

internal class ComplexTableSandboxWebViewClient(
    private val articleBaseUrlProvider: () -> String?,
    private val knownFootnoteIdsProvider: () -> Set<String>,
    private val onOpenLink: (String) -> Unit,
    private val onOpenFootnote: (String) -> Unit,
) : WebViewClient() {

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean {
        val decision = ComplexTableNavigationPolicy.decide(
            requestUrl = request?.url?.toString(),
            articleBaseUrl = articleBaseUrlProvider(),
            knownFootnoteIds = knownFootnoteIdsProvider(),
        )
        when (decision) {
            is ComplexTableNavigationDecision.OpenExternalLink -> onOpenLink(decision.url)
            is ComplexTableNavigationDecision.OpenFootnote -> onOpenFootnote(decision.footnoteId)
            ComplexTableNavigationDecision.Block -> Unit
        }
        return true
    }

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )
}

@Composable
internal fun formatComplexTableSummary(table: ArticleBodyBlock.ComplexTable): String =
    if (table.hasMergedCells) {
        stringResource(R.string.reader_complex_table_summary_merged, table.columnCount, table.rowCount)
    } else {
        stringResource(R.string.reader_complex_table_summary, table.columnCount, table.rowCount)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComplexTableSandboxDialog(
    table: ArticleBodyBlock.ComplexTable,
    articleBaseUrl: String?,
    knownFootnoteIds: Set<String>,
    onOpenLink: (String) -> Unit,
    onOpenFootnote: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val currentArticleBaseUrl by rememberUpdatedState(articleBaseUrl)
    val currentKnownFootnotes by rememberUpdatedState(knownFootnoteIds)
    val currentOnOpenLink by rememberUpdatedState(onOpenLink)
    val currentOnOpenFootnote by rememberUpdatedState(onOpenFootnote)

    val palette = remember(colorScheme) { colorScheme.toComplexTableThemePalette() }
    val htmlDocument = remember(table.rawHtml, palette, articleBaseUrl) {
        ComplexTableSandboxDocument.buildHtml(
            rawTableHtml = table.rawHtml,
            palette = palette,
            baseUrl = articleBaseUrl,
        )
    }

    val summary = formatComplexTableSummary(table)

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view, palette.isDark) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val controller = window?.let { WindowInsetsControllerCompat(it, view) }
            val previousLightStatus = controller?.isAppearanceLightStatusBars
            val previousLightNav = controller?.isAppearanceLightNavigationBars
            val useLightIcons = !palette.isDark
            controller?.isAppearanceLightStatusBars = useLightIcons
            controller?.isAppearanceLightNavigationBars = useLightIcons
            onDispose {
                if (previousLightStatus != null) {
                    controller.isAppearanceLightStatusBars = previousLightStatus
                }
                if (previousLightNav != null) {
                    controller.isAppearanceLightNavigationBars = previousLightNav
                }
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colorScheme.surface,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = table.caption ?: stringResource(R.string.reader_complex_table_title),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismissRequest) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_close),
                                contentDescription = stringResource(R.string.reader_action_close_table),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colorScheme.surfaceContainer,
                        titleContentColor = colorScheme.onSurface,
                        navigationIconContentColor = colorScheme.onSurface,
                    ),
                )
            },
        ) { innerPadding ->
            val loadedHtmlRef = remember { arrayOfNulls<String>(1) }

            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                factory = { context ->
                    WebView(context).apply {
                        setBackgroundColor(colorScheme.surface.toArgb())
                        configureSandboxedTableWebView(this)
                        webViewClient = ComplexTableSandboxWebViewClient(
                            articleBaseUrlProvider = { currentArticleBaseUrl },
                            knownFootnoteIdsProvider = { currentKnownFootnotes },
                            onOpenLink = { url -> currentOnOpenLink(url) },
                            onOpenFootnote = { id -> currentOnOpenFootnote(id) },
                        )
                        loadDataWithBaseURL(
                            ComplexTableSandboxDocument.SANDBOX_BASE_URL,
                            htmlDocument,
                            "text/html",
                            "UTF-8",
                            null,
                        )
                        loadedHtmlRef[0] = htmlDocument
                    }
                },
                update = { webView ->
                    webView.setBackgroundColor(colorScheme.surface.toArgb())
                    if (loadedHtmlRef[0] != htmlDocument) {
                        webView.loadDataWithBaseURL(
                            ComplexTableSandboxDocument.SANDBOX_BASE_URL,
                            htmlDocument,
                            "text/html",
                            "UTF-8",
                            null,
                        )
                        loadedHtmlRef[0] = htmlDocument
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.webViewClient = WebViewClient()
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView.removeAllViews()
                    webView.destroy()
                    loadedHtmlRef[0] = null
                },
            )
        }
    }
}

private fun ColorScheme.toComplexTableThemePalette(): ComplexTableThemePalette =
    ComplexTableThemePalette(
        isDark = surface.luminance() < 0.5f,
        surfaceHex = surface.toCssHex(),
        surfaceContainerLowHex = surfaceContainerLow.toCssHex(),
        surfaceContainerHighHex = surfaceContainerHigh.toCssHex(),
        onSurfaceHex = onSurface.toCssHex(),
        outlineVariantHex = outlineVariant.toCssHex(),
        primaryHex = primary.toCssHex(),
    )

private fun Color.toCssHex(): String {
    val rgb = toArgb() and 0x00FFFFFF
    return String.format(Locale.ROOT, "#%06X", rgb)
}
