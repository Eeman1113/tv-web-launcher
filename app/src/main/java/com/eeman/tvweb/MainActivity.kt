package com.eeman.tvweb

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast

/**
 * Full-screen web launcher for TV remotes: one WebView showing START_URL plus an on-screen
 * pointer driven by the D-pad, since most websites can't be navigated with arrow keys alone.
 *
 * Remote:  arrows move the pointer (hold to speed up, push past the top/bottom edge to scroll),
 *          OK clicks, Back goes back (twice on the home page to exit),
 *          Play/Pause toggles the video, Fast-forward/Rewind seek 10 s.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var cursor: CursorView

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var offline = false
    private var lastBackPress = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var dirX = 0
    private var dirY = 0
    private var heldFrames = 0
    private val mover = object : Runnable {
        override fun run() {
            if (dirX == 0 && dirY == 0) return
            stepCursor()
            handler.postDelayed(this, FRAME_MS)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = FrameLayout(this)
        web = WebView(this)
        cursor = CursorView(this)
        root.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(cursor, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        hideSystemUi()

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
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
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Desktop UA: the full site works with a pointer; the mobile site keeps
            // pushing an "open in app" page instead.
            userAgentString = DESKTOP_UA
        }
        web.isFocusable = true
        web.webViewClient = Client()
        web.webChromeClient = Chrome()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(BuildConfig.START_URL)

        cursor.centre()
    }

    // ------------------------------------------------------------------ web clients

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme ?: return true
            // Stay inside the app; ignore intent://, market:// and other app links.
            return scheme != "http" && scheme != "https"
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            offline = true
            view.loadDataWithBaseURL(null, offlinePage(), "text/html", "utf-8", null)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            CookieManager.getInstance().flush() // keep the login across restarts
        }
    }

    private inner class Chrome : WebChromeClient() {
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
            root.addView(view, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            web.visibility = View.GONE
            cursor.hideNow()
            hideSystemUi()
        }

        override fun onHideCustomView() {
            fullscreenView?.let { root.removeView(it) }
            fullscreenView = null
            fullscreenCallback = null
            web.visibility = View.VISIBLE
            hideSystemUi()
        }
    }

    // ------------------------------------------------------------------ remote keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (fullscreenView != null) {
                    if (down && event.repeatCount == 0)
                        seek(if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 10 else -10)
                    return true
                }
                val d = if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                if (down) startMove(dx = d) else if (up && dirX == d) stopMove(x = true)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (fullscreenView != null) return true
                val d = if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                if (down) startMove(dy = d) else if (up && dirY == d) stopMove(y = true)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (up) {
                    when {
                        offline -> retry()
                        fullscreenView != null -> togglePlay()
                        else -> click()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (up) onBackKey()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                if (up) togglePlay()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (up) seek(10); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (up) seek(-10); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun onBackKey() {
        when {
            fullscreenView != null -> {
                web.evaluateJavascript("document.fullscreenElement && document.exitFullscreen()", null)
                fullscreenCallback?.onCustomViewHidden()
            }
            offline -> finish()
            web.canGoBack() -> web.goBack()
            SystemClock.uptimeMillis() - lastBackPress < 2000 -> finish()
            else -> {
                lastBackPress = SystemClock.uptimeMillis()
                Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ------------------------------------------------------------------ pointer

    private fun startMove(dx: Int = dirX, dy: Int = dirY) {
        val wasIdle = dirX == 0 && dirY == 0
        dirX = dx
        dirY = dy
        cursor.show()
        if (wasIdle) {
            heldFrames = 0
            stepCursor()
            handler.postDelayed(mover, FIRST_REPEAT_MS)
        }
    }

    private fun stopMove(x: Boolean = false, y: Boolean = false) {
        if (x) dirX = 0
        if (y) dirY = 0
        if (dirX == 0 && dirY == 0) {
            handler.removeCallbacks(mover)
            heldFrames = 0
        }
    }

    private fun stepCursor() {
        heldFrames++
        val density = resources.displayMetrics.density
        val speed = (BASE_SPEED + heldFrames * ACCEL).coerceAtMost(MAX_SPEED) * density
        val pushedEdge = cursor.moveBy(dirX * speed, dirY * speed)
        if (pushedEdge && dirY != 0) {
            // Scroll whatever is under the pointer, falling back to the page itself.
            val px = (speed * 2.5f / density).toInt() * dirY
            web.evaluateJavascript(scrollJs(cursor.px / density, cursor.py / density, px), null)
        }
    }

    private fun click() {
        val target: View = fullscreenView ?: web
        val t = SystemClock.uptimeMillis()
        val x = cursor.px
        val y = cursor.py
        for ((action, time) in listOf(MotionEvent.ACTION_DOWN to t, MotionEvent.ACTION_UP to t + 60)) {
            val ev = MotionEvent.obtain(t, time, action, x, y, 0)
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            target.dispatchTouchEvent(ev)
            ev.recycle()
        }
        cursor.pulse()
    }

    // ------------------------------------------------------------------ video helpers

    private fun togglePlay() = web.evaluateJavascript(
        "(function(){var v=[...document.querySelectorAll('video')].find(e=>e.readyState>0)||document.querySelector('video');" +
            "if(v){v.paused?v.play():v.pause();}})()", null)

    private fun seek(seconds: Int) = web.evaluateJavascript(
        "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime+($seconds));}})()",
        null)

    private fun retry() {
        offline = false
        web.loadUrl(BuildConfig.START_URL)
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        web.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web.destroy()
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
        private const val FRAME_MS = 16L
        private const val FIRST_REPEAT_MS = 180L
        private const val BASE_SPEED = 3f
        private const val ACCEL = 0.45f
        private const val MAX_SPEED = 22f
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        /** Scroll the nearest scrollable ancestor of the element at (x, y), else the window. */
        private fun scrollJs(x: Float, y: Float, px: Int) = """
            (function(){
              var el = document.elementFromPoint($x, $y);
              while (el && el !== document.body) {
                var s = getComputedStyle(el);
                if (/(auto|scroll)/.test(s.overflowY) && el.scrollHeight > el.clientHeight) {
                  el.scrollBy(0, $px); return;
                }
                el = el.parentElement;
              }
              window.scrollBy(0, $px);
            })()
        """.trimIndent()
    }
}
