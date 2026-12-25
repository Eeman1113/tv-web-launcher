package com.eeman.tvweb

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Full-screen web launcher for TV remotes: one WebView showing START_URL with remote
 * navigation injected from assets/tvnav.js. Arrows move a highlight between clickable
 * things, OK opens, Back goes back; while a video fills the screen Left/Right seek and
 * OK pauses.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var navJs: String

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var offline = false
    private var editing = false          // a text box on the page has focus
    private var lastBackPress = 0L
    private var lastArrow = 0L

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = FrameLayout(this)
        web = try {
            WebView(this)
        } catch (e: Exception) {
            setContentView(TextView(this).apply {
                text = "This TV has no web engine (Android System WebView), so the app can't run."
                textSize = 24f
                setPadding(60, 60, 60, 60)
            })
            return
        }
        navJs = assets.open("tvnav.js").bufferedReader().use { it.readText() }
        root.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        hideSystemUi()

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= 21) setAcceptThirdPartyCookies(web, true)
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            if (Build.VERSION.SDK_INT >= 21) mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Desktop UA: the full site has every feature; the mobile site keeps
            // pushing an "open in app" page instead.
            userAgentString = DESKTOP_UA
        }
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.addJavascriptInterface(Bridge(), "TV")
        web.webViewClient = Client()
        web.webChromeClient = Chrome()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(BuildConfig.START_URL)
        web.requestFocus()
    }

    // ------------------------------------------------------------------ page <-> app

    /** Called from tvnav.js when a text box gains or loses focus. */
    private inner class Bridge {
        @JavascriptInterface
        fun setEditing(on: Boolean) {
            runOnUiThread {
                editing = on
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                if (on) {
                    web.requestFocus()
                    imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    imm.hideSoftInputFromWindow(web.windowToken, 0)
                    hideSystemUi()
                }
            }
        }
    }

    private fun injectNav() = web.evaluateJavascript(navJs, null)

    /** Send a remote button to the page; [onUnhandled] runs if the page didn't use it. */
    private fun sendKey(name: String, onUnhandled: (() -> Unit)? = null) {
        web.evaluateJavascript("window.__tv ? window.__tv.key('$name') : 'missing'") { result ->
            when (result?.trim('"')) {
                "missing" -> { injectNav(); web.postDelayed({ sendKey(name, onUnhandled) }, 120) }
                "none" -> onUnhandled?.invoke()
            }
        }
    }

    // ------------------------------------------------------------------ web clients

    private inner class Client : WebViewClient() {
        // Stay inside the app; ignore intent://, market:// and other app links.
        private fun blocked(url: String?) = url == null || !(url.startsWith("http://") || url.startsWith("https://"))

        @TargetApi(24)
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            blocked(request.url.toString())

        @Deprecated("Called on Android < 7")
        override fun shouldOverrideUrlLoading(view: WebView, url: String?) = blocked(url)

        @TargetApi(23)
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) showOffline(view)
        }

        @Deprecated("Called on Android < 6, main frame only")
        override fun onReceivedError(view: WebView, errorCode: Int, description: String?, failingUrl: String?) {
            showOffline(view)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (!offline) injectNav()
            flushCookies() // keep the login across restarts
        }
    }

    private inner class Chrome : WebChromeClient() {
        @TargetApi(21)
        override fun onPermissionRequest(request: PermissionRequest) {
            // Allow DRM (Widevine) so paid streams can play; refuse camera/mic.
            val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            runOnUiThread {
                if (allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
            }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            fullscreenView?.let { root.removeView(it) }
            fullscreenView = view
            fullscreenCallback = callback
            root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            web.visibility = View.GONE
            hideSystemUi()
        }

        override fun onHideCustomView() {
            fullscreenView?.let { root.removeView(it) }
            fullscreenView = null
            fullscreenCallback = null
            web.visibility = View.VISIBLE
            web.requestFocus()
            hideSystemUi()
        }
    }

    private fun showOffline(view: WebView) {
        offline = true
        view.loadDataWithBaseURL(null, offlinePage(), "text/html", "utf-8", null)
    }

    private fun flushCookies() {
        if (Build.VERSION.SDK_INT >= 21) CookieManager.getInstance().flush()
    }

    // ------------------------------------------------------------------ remote keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::web.isInitialized) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP

        // Typing in a text box: let the box handle caret keys, OK and the keyboard.
        if (editing) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> return super.dispatchKeyEvent(event)
            }
        }

        val arrow = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            else -> null
        }
        if (arrow != null) {
            if (down) {
                val now = SystemClock.uptimeMillis()
                // Holding an arrow repeats, but not faster than the page can follow.
                if (event.repeatCount == 0 || now - lastArrow > REPEAT_MS) {
                    lastArrow = now
                    if (fullscreenView != null) fullscreenArrow(arrow) else sendKey(arrow)
                }
            }
            return true
        }

        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (up) when {
                    offline -> retry()
                    fullscreenView != null -> sendKey("playpause")
                    else -> sendKey("ok")
                }
                return true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (up) onBackKey()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                if (up) sendKey("playpause")
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (up) sendKey("ff"); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (up) sendKey("rew"); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Video in the WebView's own full-screen layer: Left/Right seek, Up/Down do nothing. */
    private fun fullscreenArrow(arrow: String) {
        when (arrow) {
            "left" -> sendKey("rew")
            "right" -> sendKey("ff")
        }
    }

    private fun onBackKey() {
        when {
            fullscreenView != null -> {
                web.evaluateJavascript(
                    "(function(){var d=document;if(d.exitFullscreen&&d.fullscreenElement){d.exitFullscreen();}" +
                        "else if(d.webkitExitFullscreen){d.webkitExitFullscreen();}})()", null)
                fullscreenCallback?.onCustomViewHidden()
            }
            offline -> finish()
            else -> sendKey("back") { historyBackOrExit() }
        }
    }

    private fun historyBackOrExit() {
        when {
            web.canGoBack() -> web.goBack()
            SystemClock.uptimeMillis() - lastBackPress < 2000 -> finish()
            else -> {
                lastBackPress = SystemClock.uptimeMillis()
                Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun retry() {
        offline = false
        web.loadUrl(BuildConfig.START_URL)
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !editing) hideSystemUi()
    }

    override fun onPause() {
        super.onPause()
        if (!::web.isInitialized) return
        flushCookies()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.onResume()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::web.isInitialized) web.saveState(outState)
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    private fun offlinePage() = """
        <html><body style="background:#000;color:#eee;font-family:sans-serif;display:flex;
        align-items:center;justify-content:center;height:100vh;margin:0;font-size:28px;text-align:center">
        <div>${getString(R.string.offline)}</div></body></html>
    """.trimIndent()

    companion object {
        private const val REPEAT_MS = 110L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"
    }
}
