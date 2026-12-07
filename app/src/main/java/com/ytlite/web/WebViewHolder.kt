package com.ytlite.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.ytlite.YtApp
import com.ytlite.adblock.ScriptRepository
import com.ytlite.playback.WebPlayer

/**
 * Giữ MỘT WebView duy nhất cho cả process, tách khỏi vòng đời Activity:
 * Activity bị huỷ/tạo lại (xoay màn hình, thoát ra) thì video vẫn chạy tiếp.
 */
@SuppressLint("StaticFieldLeak")
object WebViewHolder {

    interface UiHost {
        fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback)
        fun onHideCustomView()
        fun onProgress(progress: Int)
        fun openExternal(uri: Uri)
        fun onWebViewLost()
    }

    var ui: UiHost? = null

    private val main = Handler(Looper.getMainLooper())
    private var wrapper: MutableContextWrapper? = null
    private var webView: BgWebView? = null
    private var scriptHandler: ScriptHandler? = null

    /** Script dùng cho máy không hỗ trợ DOCUMENT_START_SCRIPT (inject ở onPageStarted). */
    @Volatile
    var fallbackScript: String? = null
        private set

    /** Đặt true khi đổi cài đặt cần cài lại script. */
    @Volatile
    var scriptsDirty = false

    val commands = object : WebPlayer.Commands {
        override fun play() = eval("window.__ytl&&__ytl.play()")
        override fun pause() = eval("window.__ytl&&__ytl.pause()")
        override fun seek(positionMs: Long) = eval("window.__ytl&&__ytl.seek($positionMs)")
        override fun next() = eval("window.__ytl&&__ytl.next()")
        override fun previous() = eval("window.__ytl&&__ytl.prev()")
    }

    val player: WebPlayer by lazy { WebPlayer(commands) }

    val current: BgWebView? get() = webView

    /** Lấy WebView để gắn vào Activity (tạo nếu chưa có). */
    fun obtain(activity: Activity): BgWebView {
        val w = webView ?: create(activity.applicationContext)
        wrapper?.baseContext = activity
        (w.parent as? ViewGroup)?.removeView(w)
        return w
    }

    /** Activity bị huỷ: gỡ WebView ra nhưng KHÔNG destroy, để tiếp tục phát. */
    fun detach(activity: Activity) {
        val w = webView ?: return
        if (wrapper?.baseContext === activity) {
            (w.parent as? ViewGroup)?.removeView(w)
            wrapper?.baseContext = activity.applicationContext
        }
        if (ui === activity) ui = null
    }

    fun eval(js: String) {
        main.post { webView?.evaluateJavascript(js, null) }
    }

    fun reinstallScriptsAndReload() {
        val w = webView ?: return
        installScripts(w)
        scriptsDirty = false
        w.reload()
    }

    /** Renderer bị crash/bị kill: bỏ WebView cũ, Activity sẽ tạo lại. */
    fun onRendererGone(view: WebView) {
        if (view !== webView) return
        (view.parent as? ViewGroup)?.removeView(view)
        scriptHandler = null
        view.destroy()
        webView = null
        ui?.onWebViewLost()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(appContext: Context): BgWebView {
        if (com.ytlite.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        val ctx = MutableContextWrapper(appContext)
        wrapper = ctx
        val w = BgWebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            // Bỏ dấu hiệu WebView ("; wv", "Version/4.0") để YouTube/Google coi như Chrome.
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(Regex("""Version/\d+\.\d+\s"""), "")
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(w, true)
        }
        w.isVerticalScrollBarEnabled = false
        w.setBackgroundColor(0)
        w.addJavascriptInterface(JsBridge(), "YtlAndroid")
        w.webViewClient = YtWebViewClient()
        w.webChromeClient = YtChromeClient()
        installScripts(w)
        webView = w
        return w
    }

    private fun installScripts(w: WebView) {
        val script = ScriptRepository.build(YtApp.instance)
        scriptHandler?.remove()
        scriptHandler = null
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(
                w, script, setOf("https://youtube.com", "https://*.youtube.com"),
            )
            fallbackScript = null
        } else {
            fallbackScript = script
        }
    }
}
