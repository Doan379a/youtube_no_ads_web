package com.ytlite.web

import android.content.Context
import android.view.View
import android.webkit.WebView
import com.ytlite.data.Prefs

/**
 * WebView không bị Chromium coi là "ẩn" khi app ra nền / tắt màn hình.
 * Kết hợp với override document.hidden trong core.js để YouTube không tự pause.
 */
class BgWebView(context: Context) : WebView(context) {

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (Prefs.bgPlay && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    /** Khi Activity stop, decor view chuyển INVISIBLE → Chromium gọi WebContents.onHide() và pause media. */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        if (Prefs.bgPlay && visibility != View.VISIBLE) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
        } else {
            super.onVisibilityChanged(changedView, visibility)
        }
    }
}
