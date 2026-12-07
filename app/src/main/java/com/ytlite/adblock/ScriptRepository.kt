package com.ytlite.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ytlite.data.Prefs
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Ghép script inject: cấu hình + core.js (trong assets) + extra.js (tải từ xa, tuỳ chọn).
 * extra.js cho phép vá nhanh khi YouTube đổi giao diện mà không cần build lại app.
 */
object ScriptRepository {
    private const val EXTRA_FILE = "extra.js"
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var coreCache: String? = null

    fun build(context: Context): String {
        val core = coreCache ?: context.assets.open("js/core.js").bufferedReader().use { it.readText() }
            .also { coreCache = it }
        val cfg = JSONObject()
            .put("adblock", Prefs.adblock)
            .put("bg", Prefs.bgPlay)
            .put("sb", Prefs.sponsorBlock)
        val extra = File(context.filesDir, EXTRA_FILE).takeIf { it.exists() }?.readText().orEmpty()
        return buildString {
            append("window.__ytlCfg=").append(cfg).append(";\n")
            append(core).append("\n")
            if (extra.isNotBlank()) {
                append(";try{\n").append(extra).append("\n}catch(e){console.error('ytl extra',e)}\n")
            }
        }
    }

    /**
     * Tải extra.js từ URL trong cài đặt. URL rỗng → xoá file.
     * callback(error) chạy trên main thread; error == null là thành công.
     */
    fun refreshRemote(context: Context, callback: ((String?) -> Unit)?) {
        val app = context.applicationContext
        val url = Prefs.scriptUrl
        io.execute {
            val file = File(app.filesDir, EXTRA_FILE)
            val error: String? = try {
                if (url.isEmpty()) {
                    file.delete()
                    null
                } else {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    try {
                        if (conn.responseCode !in 200..299) {
                            "HTTP ${conn.responseCode}"
                        } else {
                            val text = conn.inputStream.bufferedReader().use { it.readText() }
                            file.writeText(text)
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            if (callback != null) main.post { callback(error) }
        }
    }
}
