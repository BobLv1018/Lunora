package com.lladlam.melox.ui.account

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import com.lladlam.melox.ui.theme.MeloXTheme
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lladlam.melox.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lladlam.melox.core.provider.bilibili.BilibiliSessionStore
import com.lladlam.melox.ui.legal.MeloXLegalLinks
import kotlinx.coroutines.delay

// A WebView in the player backdrop is drawn again when glass, lyrics or the IME
// invalidate that layer. Keep the complete challenge in its own opaque window.
@Composable
fun BilibiliLoginScreen(onDismiss: () -> Unit, onLoggedIn: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) onLoggedIn() else onDismiss()
    }
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            launcher.launch(Intent(context, BilibiliLoginActivity::class.java))
        }
    }
}

class BilibiliLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE))
        setContent {
            MeloXTheme {
                MobileLoginPage(onDismiss = { finish() }, onLoggedIn = {
                    setResult(Activity.RESULT_OK)
                    finish()
                })
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MobileLoginPage(onDismiss: () -> Unit, onLoggedIn: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    BackHandler { webView?.takeIf(WebView::canGoBack)?.goBack() ?: onDismiss() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val loggedIn by rememberUpdatedState(onLoggedIn)
    var failed by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var rendererGone by remember { mutableStateOf(false) }
    LaunchedEffect(webView, lifecycle, rendererGone) {
        if (rendererGone) return@LaunchedEffect
        if (webView == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (!done) {
                val cookie = CookieManager.getInstance().getCookie("https://api.bilibili.com/").orEmpty()
                if (BilibiliSessionStore.hasRequiredCookies(cookie)) {
                    BilibiliSessionStore.write(context, collectBilibiliCookies())
                    done = true
                    loggedIn()
                    break
                }
                delay(900)
            }
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(18.dp, 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.action_cancel), Modifier.clickable(onClick = onDismiss).padding(8.dp), color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.account_login_bilibili), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(48.dp))
        }
        // Keep the WebView at a stable size while redirects and keyboard changes occur.
        Box(Modifier.weight(1f).fillMaxWidth().background(androidx.compose.ui.graphics.Color.White)) {
            if (!rendererGone) AndroidView(factory = { viewContext ->
                WebView(viewContext).apply {
                    webView = this
                    CookieManager.getInstance().let { manager ->
                        manager.setAcceptCookie(true)
                        manager.setAcceptThirdPartyCookies(this, true)
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.useWideViewPort = true
                    if (android.os.Build.VERSION.SDK_INT >= 33) settings.setAlgorithmicDarkeningAllowed(false)
                    setBackgroundColor(android.graphics.Color.WHITE)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                            if (!request.isForMainFrame) return false
                            val host = request.url.host.orEmpty().lowercase()
                            return request.url.scheme != "https" || (host != "bilibili.com" && !host.endsWith(".bilibili.com"))
                        }
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            rendererGone = true
                            failed = true
                            loading = false
                            return true
                        }
                        override fun onPageCommitVisible(view: WebView, url: String) { loading = false }
                        override fun onPageFinished(view: WebView, url: String) { loading = false }
                        override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                            if (request.isForMainFrame) { failed = true; loading = false }
                        }
                        override fun onReceivedHttpError(view: WebView, request: android.webkit.WebResourceRequest, response: android.webkit.WebResourceResponse) {
                            if (request.isForMainFrame && response.statusCode >= 400) { failed = true; loading = false }
                        }
                    }
                    loadUrl(MobileLogin)
                }
            }, modifier = Modifier.fillMaxSize(), onReset = null, onRelease = { view ->
                if (webView === view) webView = null
                if (!rendererGone) {
                    view.stopLoading()
                    view.webChromeClient = null
                    view.webViewClient = WebViewClient()
                }
                view.destroy()
            })
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            if (failed) Surface(Modifier.fillMaxSize()) {
                Box(contentAlignment = Alignment.Center) {
                    Button(onClick = {
                        failed = false
                        loading = true
                        if (rendererGone) rendererGone = false else webView?.loadUrl(MobileLogin)
                    }) { Text("登录页面加载失败，点击重试") }
                }
            }
        }
        MeloXLegalLinks(
            modifier = Modifier.padding(vertical = 6.dp),
            tint = androidx.compose.ui.graphics.Color(0xFFFB7299),
        )
    }
}

private const val MobileLogin = "https://passport.bilibili.com/h5-app/passport/login"

private fun collectBilibiliCookies(): String {
    val manager = CookieManager.getInstance()
    val values = linkedMapOf<String, String>()
    listOf("https://m.bilibili.com/", "https://www.bilibili.com/", "https://passport.bilibili.com/", "https://api.bilibili.com/", "https://bilibili.com/").forEach { url ->
        manager.getCookie(url)?.split(';')?.forEach { item ->
            val parts = item.trim().split('=', limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) values[parts[0]] = parts[1]
        }
    }
    return values.toSortedMap().entries.joinToString("; ") { (key, value) -> "$key=$value" }
}
