package com.ytlite.web

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.ytlite.adblock.AdBlocker
import com.ytlite.data.Prefs

class YtWebViewClient : WebViewClient() {

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (Prefs.adblock && AdBlocker.shouldBlock(request.url)) return AdBlocker.emptyResponse()
        return null
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        when (uri.scheme?.lowercase()) {
            "http", "https" -> Unit
            "vnd.youtube" -> {
                UrlResolver.normalize(uri)?.let { view.loadUrl(it) }
                return true
            }
            "intent" -> {
                // Link "Mở trong ứng dụng YouTube" → mở luôn trong WebView
                val fallback = Regex("""S\.browser_fallback_url=([^;]+)""").find(uri.toString())
                    ?.groupValues?.get(1)?.let { Uri.decode(it) }
                fallback?.let { Uri.parse(it) }?.let { UrlResolver.normalize(it) }?.let { view.loadUrl(it) }
                return true
            }
            else -> {
                WebViewHolder.ui?.openExternal(uri)
                return true
            }
        }
        val host = uri.host.orEmpty()
        // youtube.com/redirect?q=<link ngoài> → mở bằng trình duyệt
        if (UrlResolver.isYouTubeHost(host) && uri.path == "/redirect") {
            uri.getQueryParameter("q")?.let { WebViewHolder.ui?.openExternal(Uri.parse(it)) }
            return true
        }
        if (UrlResolver.isInternalHost(host)) return false
        WebViewHolder.ui?.openExternal(uri)
        return true
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        // Máy có WebView quá cũ: inject muộn (kém hiệu quả hơn nhưng vẫn có CSS + skip quảng cáo)
        WebViewHolder.fallbackScript?.let { view.evaluateJavascript(it, null) }
    }

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        view.evaluateJavascript("window.__ytl&&__ytl.report()", null)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
        WebViewHolder.onRendererGone(view)
        return true
    }
}
