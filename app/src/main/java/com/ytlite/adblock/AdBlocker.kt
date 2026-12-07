package com.ytlite.adblock

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Lớp 1: chặn request quảng cáo/tracking ở tầng mạng.
 * Lưu ý: video quảng cáo YouTube đi chung domain googlevideo.com với video thường,
 * nên lớp này chỉ chặn được phần phụ (ad server, ping, tracking). Phần chính do core.js xử lý.
 */
object AdBlocker {

    private val blockedHosts = setOf(
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "googletagservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "adservice.google.com",
        "imasdk.googleapis.com",
        "ads.youtube.com",
    )

    private val blockedYtPaths = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/ptracking",
        "/get_midroll_",
        "/youtubei/v1/log_event",
        "/api/stats/atr",
    )

    fun shouldBlock(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return false
        if (blockedHosts.any { host == it || host.endsWith(".$it") }) return true
        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            val path = uri.path.orEmpty()
            if (blockedYtPaths.any { path.startsWith(it) }) return true
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))).apply {
            setStatusCodeAndReasonPhrase(204, "No Content")
            responseHeaders = mapOf("Access-Control-Allow-Origin" to "*")
        }
}
