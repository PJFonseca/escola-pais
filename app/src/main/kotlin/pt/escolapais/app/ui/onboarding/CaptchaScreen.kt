package pt.escolapais.app.ui.onboarding

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import pt.escolapais.app.R
import pt.escolapais.app.ui.components.EmptyState

/**
 * Página do portal para "confirmar que é uma pessoa" (captcha), dentro da app. A app nunca contorna o captcha
 * nem repete o login sozinha: o encarregado resolve aqui e depois volta a tentar.
 *
 * Só carrega `https` e só navega dentro do domínio do portal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CaptchaScreen(url: String?, onClose: () -> Unit) {
    val uri = remember(url) { url?.let { runCatching { Uri.parse(it) }.getOrNull() }?.takeIf { it.scheme == "https" && !it.host.isNullOrBlank() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(uri?.host ?: stringResource(R.string.captcha_title)) },
                actions = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
            )
        },
    ) { padding ->
        if (uri == null) {
            EmptyState(
                Icons.Outlined.Info, stringResource(R.string.captcha_no_url_title), Modifier.padding(padding).padding(16.dp),
                text = stringResource(R.string.captcha_no_url_text),
                actionLabel = stringResource(R.string.action_close), onAction = onClose,
            )
            return@Scaffold
        }
        var loading by remember { mutableStateOf(true) }
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true // o captcha precisa de JavaScript
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val target = request.url
                                return !(target.scheme == "https" && target.host == uri.host)
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading = true }
                            override fun onPageFinished(view: WebView, url: String?) { loading = false }
                        }
                        loadUrl(uri.toString())
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
            )
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
