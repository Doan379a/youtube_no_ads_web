package com.ytlite.web

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import com.ytlite.adblock.SponsorBlock
import com.ytlite.data.Prefs
import com.ytlite.playback.WebPlayer
import org.json.JSONObject

/** Nhận sự kiện từ core.js (window.YtlAndroid). Các method chạy trên thread JavaBridge. */
class JsBridge {
    private val main = Handler(Looper.getMainLooper())
    private val idRegex = Regex("""^[\w-]{6,20}$""")

    @JavascriptInterface
    fun onState(json: String) {
        val info = try {
            val o = JSONObject(json)
            WebPlayer.Info(
                id = o.optString("id"),
                playing = o.optBoolean("playing"),
                positionMs = o.optLong("pos"),
                durationMs = o.optLong("dur"),
                rate = o.optDouble("rate", 1.0).toFloat().takeIf { it > 0f } ?: 1f,
                title = o.optString("title"),
                artist = o.optString("artist"),
                artwork = o.optString("art"),
                isAd = o.optBoolean("ad"),
                ended = o.optBoolean("ended"),
            )
        } catch (_: Exception) {
            return
        }
        main.post { WebViewHolder.player.update(info) }
    }

    @JavascriptInterface
    fun onVideo(id: String) {
        if (!Prefs.sponsorBlock || !idRegex.matches(id)) return
        SponsorBlock.fetch(id, Prefs.sbCategories) { segments ->
            WebViewHolder.eval("window.__ytl&&__ytl.setSegments('$id',$segments)")
        }
    }
}
