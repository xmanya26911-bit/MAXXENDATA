package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.VaultViewModel
import com.example.ui.theme.LocalVaultGlassStyle

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ThemeStudioScreen(
    viewModel: VaultViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val glass = LocalVaultGlassStyle.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var savedThisSession by remember { mutableStateOf(false) }

    val handleClose = {
        if (!savedThisSession) {
            viewModel.discardUnsavedThemePreview()
        }
        onBack()
    }

    BackHandler(onBack = handleClose)

    val initialJson = remember { viewModel.getCurrentThemeJson() }

    val webView = remember {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onThemePreview(json: String) {
                        mainHandler.post {
                            savedThisSession = false
                            viewModel.previewThemeJson(json)
                        }
                    }

                    @JavascriptInterface
                    fun onThemeSave(json: String) {
                        mainHandler.post {
                            savedThisSession = true
                            hostView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            viewModel.saveThemeJson(json)
                        }
                    }

                    @JavascriptInterface
                    fun onThemeReset() {
                        mainHandler.post {
                            savedThisSession = true
                            hostView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.resetThemeToDefault()
                        }
                    }
                },
                "MaxxendataThemeBridge"
            )

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url?.toString().orEmpty()
                    return uri != STUDIO_ASSET_URL
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val safeArg = initialJson
                        .replace("\\", "\\\\")
                        .replace("'", "\\'")
                    view?.evaluateJavascript("window.initThemeStudio('$safeArg');", null)
                }
            }

            loadUrl(STUDIO_ASSET_URL)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!savedThisSession) {
                viewModel.discardUnsavedThemePreview()
            }
            webView.removeJavascriptInterface("MaxxendataThemeBridge")
            webView.destroy()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(
            color = glass.cardContainerColor,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = handleClose,
                        modifier = Modifier.testTag("theme_studio_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Liquid Glass Studio",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Interactive HTML5 Colour Wheel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        AndroidView(
            factory = { webView },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("theme_studio_webview")
        )
    }
}

private const val STUDIO_ASSET_URL = "file:///android_asset/glass_theme_studio.html"
