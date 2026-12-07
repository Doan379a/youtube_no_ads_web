package com.ytlite.web

import android.content.Intent
import android.net.Uri

/** Chuẩn hoá link YouTube nhận từ Intent (VIEW / SEND) thành URL m.youtube.com. */
object UrlResolver {
    const val HOME = "https://m.youtube.com/"

    private val urlRegex = Regex("""https?://\S+""")
    private val idRegex = Regex("""^[\w-]{11}$""")

    fun fromIntent(intent: Intent?): String? {
        intent ?: return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { normalize(it) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.let { urlRegex.find(it)?.value }
                ?.let { normalize(Uri.parse(it)) }
            else -> null
        }
    }

    fun normalize(uri: Uri): String? {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "vnd.youtube") {
            val id = uri.schemeSpecificPart?.substringBefore('?')?.trim('/')
            return if (id != null && idRegex.matches(id)) watch(id) else HOME
        }
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        return when {
            host == "youtu.be" -> {
                val id = uri.pathSegments.firstOrNull()
                if (id != null && idRegex.matches(id)) {
                    val t = uri.getQueryParameter("t")
                    watch(id) + (t?.let { "&t=$it" } ?: "")
                } else HOME
            }
            isYouTubeHost(host) -> uri.buildUpon().scheme("https").authority("m.youtube.com").build().toString()
            else -> null
        }
    }

    fun watch(id: String) = "https://m.youtube.com/watch?v=$id"

    fun isYouTubeHost(host: String) =
        host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" ||
            host.endsWith("youtube-nocookie.com")

    /** Host được phép mở bên trong WebView (YouTube + đăng nhập Google). */
    fun isInternalHost(host: String): Boolean {
        val h = host.lowercase()
        return isYouTubeHost(h) ||
            h.endsWith("gstatic.com") ||
            h.endsWith("googleusercontent.com") ||
            h.endsWith("ytimg.com") ||
            Regex("""^([\w-]+\.)*google\.[a-z.]+$""").matches(h)
    }
}
