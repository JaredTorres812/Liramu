package com.applemusic.android.ui.auth

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

private class WebSessionBridge(
    private val onCaptured: (userToken: String, devToken: String) -> Unit,
    private val onFormVisible: () -> Unit
) {
    private val delivered = AtomicBoolean(false)

    /** La web avisa que el formulario de Apple ya está en pantalla (aislado y a pantalla completa). */
    @JavascriptInterface
    fun onLoginFormVisible() {
        onFormVisible()
    }

    @JavascriptInterface
    fun onSessionReady(userToken: String, devToken: String) {
        if (userToken.isNotBlank() && delivered.compareAndSet(false, true)) {
            onCaptured(userToken.trim(), devToken.trim())
        }
    }

    fun tryDeliverFromCookie(cookieString: String?) {
        if (cookieString.isNullOrBlank() || delivered.get()) return
        val match = COOKIE_REGEX.find(cookieString) ?: return
        val token = runCatching { URLDecoder.decode(match.groupValues[1].trim(), "UTF-8") }
            .getOrDefault(match.groupValues[1].trim())
        if (token.isNotBlank() && delivered.compareAndSet(false, true)) {
            onCaptured(token, "")
        }
    }

    private companion object {
        val COOKIE_REGEX = Regex("""(?:^|;\s*)media-user-token=([^;]+)""")
    }
}

/**
 * Inicio de sesión en un solo paso con Apple Music:
 * - Carga `/login` detrás de una pantalla de carga: nunca se ve el catálogo, los carteles de país ni
 *   la promoción de la web; en cuanto Apple abre su formulario, se muestra solo ese formulario a pantalla completa.
 * - Si ya se inició sesión antes en este teléfono, escribe el Apple ID recordado y pulsa "Continuar"
 *   para llegar directo a la contraseña ("Otra cuenta" lo olvida y empieza de cero).
 * - Captura al instante `media-user-token` + `developerToken` (cookies, localStorage o MusicKit)
 *   y cierra el diálogo con una transición "Conectando tu cuenta…".
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppleMusicWebSessionDialog(
    storefront: String,
    onDismiss: () -> Unit,
    onSessionCaptured: (userToken: String, devToken: String) -> Unit,
    prefillRememberedAppleId: Boolean = true
) {
    val startUrl = "https://music.apple.com/${storefront.ifBlank { "mx" }}/login"
    val appContext = LocalContext.current.applicationContext
    var progress by remember { mutableIntStateOf(0) }
    var isConnectingSession by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var rememberedAppleId by remember {
        mutableStateOf(if (prefillRememberedAppleId) AppleIdMemory.get(appContext) else "")
    }
    // Cada valor crea un WebView nuevo (se usa al pulsar "Otra cuenta").
    var webViewGeneration by remember { mutableIntStateOf(0) }
    // Mientras sea false, una pantalla de carga tapa la web de Apple Music.
    var loginFormVisible by remember { mutableStateOf(false) }

    LaunchedEffect(webViewGeneration) {
        loginFormVisible = false
        // Plan B: si no se detecta el formulario, mostrar la web tal cual para no dejar al usuario esperando.
        delay(LOGIN_FORM_FALLBACK_MS)
        loginFormVisible = true
    }

    Dialog(
        onDismissRequest = {
            webViewRef?.destroy()
            webViewRef = null
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isConnectingSession) "Conectando tu cuenta…" else "Iniciar sesión en Apple Music",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                webViewRef?.destroy()
                                webViewRef = null
                                onDismiss()
                            }
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cerrar")
                        }
                    },
                    actions = {
                        if (rememberedAppleId.isNotBlank() && !isConnectingSession) {
                            TextButton(
                                onClick = {
                                    AppleIdMemory.clear(appContext)
                                    rememberedAppleId = ""
                                    progress = 0
                                    webViewGeneration++
                                }
                            ) {
                                Text("Otra cuenta", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                key(webViewGeneration) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                val bridge = WebSessionBridge(
                                    onCaptured = { userToken, devToken ->
                                        post {
                                            isConnectingSession = true
                                            CookieManager.getInstance().flush()
                                            stopLoading()
                                            destroy()
                                            webViewRef = null
                                            onSessionCaptured(userToken, devToken)
                                        }
                                    },
                                    onFormVisible = { post { loginFormVisible = true } }
                                )

                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    setSupportMultipleWindows(false)
                                    javaScriptCanOpenWindowsAutomatically = true
                                    userAgentString = userAgentString.replace("; wv", "")
                                }
                                val webView = this
                                CookieManager.getInstance().apply {
                                    setAcceptCookie(true)
                                    setAcceptThirdPartyCookies(webView, true)
                                }
                                addJavascriptInterface(bridge, "WebAuthBridge")
                                AppleIdFormHelper.install(
                                    webView = webView,
                                    rememberedAppleId = rememberedAppleId
                                ) { typedAppleId ->
                                    // Ya se ve el campo de contraseña: guardar el Apple ID para la próxima vez.
                                    loginFormVisible = true
                                    if (typedAppleId.isNotBlank()) {
                                        AppleIdMemory.save(appContext, typedAppleId)
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView,
                                        request: WebResourceRequest
                                    ): Boolean {
                                        bridge.tryDeliverFromCookie(
                                            CookieManager.getInstance().getCookie("https://music.apple.com")
                                        )
                                        return false
                                    }

                                    override fun onPageStarted(
                                        view: WebView,
                                        url: String?,
                                        favicon: Bitmap?
                                    ) {
                                        bridge.tryDeliverFromCookie(
                                            CookieManager.getInstance().getCookie("https://music.apple.com")
                                        )
                                    }

                                    override fun onPageFinished(view: WebView, url: String?) {
                                        CookieManager.getInstance().flush()
                                        bridge.tryDeliverFromCookie(
                                            CookieManager.getInstance().getCookie("https://music.apple.com")
                                        )
                                        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
                                        if (host == "music.apple.com") {
                                            view.evaluateJavascript(SESSION_WATCHER_JS, null)
                                        } else if (host.isNotBlank()) {
                                            // Apple abrió su página de inicio de sesión fuera de la web del reproductor: mostrarla.
                                            loginFormVisible = true
                                            if (host.endsWith("apple.com")) {
                                                view.evaluateJavascript(SESSION_WATCHER_JS, null)
                                            }
                                        }
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                                        progress = newProgress
                                    }
                                }
                                loadUrl(startUrl)
                                webViewRef = this
                            }
                        },
                        onRelease = { it.destroy() }
                    )
                }

                if (!loginFormVisible && !isConnectingSession) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Abriendo inicio de sesión de Apple…",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (loginFormVisible && progress in 1..99 && !isConnectingSession) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                    )
                }

                if (isConnectingSession) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Conectando tu cuenta…",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val LOGIN_FORM_FALLBACK_MS = 12_000L

private val SESSION_WATCHER_JS = """
    (function () {
      if (window.__amWatcherStarted) return;
      window.__amWatcherStarted = true;
      var tries = 0;
      var signInClicks = 0;
      var lastSignInClickTry = -100;
      var authFrame = null;
      var isolateStyle = null;
      var ISOLATE_CSS =
        'html, body { visibility: hidden !important; overflow: hidden !important; background: #fff !important; }' +
        'iframe[data-liramu-auth] { visibility: visible !important; position: fixed !important;' +
        ' top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
        ' width: 100vw !important; height: 100vh !important; max-width: none !important; max-height: none !important;' +
        ' margin: 0 !important; border: 0 !important; border-radius: 0 !important; transform: none !important;' +
        ' opacity: 1 !important; z-index: 2147483647 !important; background: #fff !important; }';
      function readCookieToken() {
        try {
          var m = document.cookie.match(/(?:^|;\s*)media-user-token=([^;]+)/);
          if (m && m[1]) return decodeURIComponent(m[1]);
        } catch (e) {}
        return '';
      }
      // El formulario de Apple es un iframe grande que la web pone encima del catálogo.
      function findAuthFrame() {
        var frames = document.querySelectorAll('iframe');
        for (var i = 0; i < frames.length; i++) {
          var f = frames[i];
          var r = f.getBoundingClientRect();
          var cs = window.getComputedStyle(f);
          if (r.width >= 240 && r.height >= 240 && cs.display !== 'none' && parseFloat(cs.opacity || '1') > 0.05) return f;
        }
        return null;
      }
      // Deja visible solo el formulario, a pantalla completa (sin catálogo, carteles ni promociones detrás).
      function isolate(frame) {
        if (authFrame !== frame) {
          if (authFrame) authFrame.removeAttribute('data-liramu-auth');
          authFrame = frame;
          frame.setAttribute('data-liramu-auth', '1');
        }
        if (!isolateStyle) {
          isolateStyle = document.createElement('style');
          isolateStyle.id = 'liramu-auth-isolate';
          isolateStyle.textContent = ISOLATE_CSS;
        }
        if (!isolateStyle.parentNode) {
          (document.head || document.documentElement).appendChild(isolateStyle);
          try { WebAuthBridge.onLoginFormVisible(); } catch (e) {}
        }
      }
      // Si el formulario se cierra, volver a mostrar la web para no dejar la pantalla en blanco.
      function release() {
        if (isolateStyle && isolateStyle.parentNode) isolateStyle.parentNode.removeChild(isolateStyle);
        if (authFrame) authFrame.removeAttribute('data-liramu-auth');
        authFrame = null;
      }
      function findSignInButton() {
        var btn = document.querySelector('button[data-testid="sign-in-button"], button.web-navigation__auth-button, a[href*="/login"]');
        if (btn) return btn;
        var buttons = document.querySelectorAll('button');
        for (var i = 0; i < buttons.length; i++) {
          var text = (buttons[i].textContent || '').trim().toLowerCase();
          if (text === 'iniciar sesión' || text === 'sign in') return buttons[i];
        }
        return null;
      }
      function check() {
        tries++;
        try {
          var mk = window.MusicKit && MusicKit.getInstance && MusicKit.getInstance();
          var dev = (mk && mk.developerToken) || '';
          if (mk && mk.musicUserToken) {
            WebAuthBridge.onSessionReady(mk.musicUserToken, dev);
            return;
          }
          var lsToken = window.localStorage && window.localStorage.getItem('music.ampwebplay.media-user-token');
          if (lsToken) {
            WebAuthBridge.onSessionReady(lsToken, dev);
            return;
          }
          var ckToken = readCookieToken();
          if (ckToken) {
            WebAuthBridge.onSessionReady(ckToken, dev);
            return;
          }
          if (location.hostname === 'music.apple.com') {
            if (authFrame && !authFrame.isConnected) release();
            var frame = findAuthFrame();
            if (frame) {
              isolate(frame);
            } else if (tries >= 4 && signInClicks < 3 && tries - lastSignInClickTry >= 12) {
              // Si Apple deja el portal web sin abrir el formulario, pulsar "Iniciar sesión" (hasta 3 veces).
              var btn = findSignInButton();
              if (btn) {
                signInClicks++;
                lastSignInClickTry = tries;
                btn.click();
              }
            }
          }
        } catch (e) {}
        if (tries < 1200) setTimeout(check, 250);
      }
      check();
    })();
""".trimIndent()
