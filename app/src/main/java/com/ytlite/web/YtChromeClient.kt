package com.ytlite.web

import android.graphics.Bitmap
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView

class YtChromeClient : WebChromeClient() {

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        val host = WebViewHolder.ui
        if (host == null) {
            callback.onCustomViewHidden()
            return
        }
        host.onShowCustomView(view, callback)
    }

    override fun onHideCustomView() {
        WebViewHolder.ui?.onHideCustomView()
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        WebViewHolder.ui?.onProgress(newProgress)
    }

    /** Bỏ icon play xám mặc định của WebView trên poster video. */
    override fun getDefaultVideoPoster(): Bitmap =
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
}
