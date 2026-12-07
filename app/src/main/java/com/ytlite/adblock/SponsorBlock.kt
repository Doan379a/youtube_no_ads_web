package com.ytlite.adblock

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * SponsorBlock API, dùng endpoint hash-prefix để không gửi video ID thật lên server.
 * https://wiki.sponsor.ajay.app/w/API_Docs
 */
object SponsorBlock {
    private val io = Executors.newSingleThreadExecutor()
    private val cache = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 50
    }

    /** callback nhận JSON dạng [[start,end],...] (giây), chạy trên thread nền. */
    fun fetch(videoId: String, categories: Set<String>, callback: (String) -> Unit) {
        if (categories.isEmpty()) return
        val key = videoId + categories.sorted().joinToString()
        synchronized(cache) { cache[key] }?.let { return callback(it) }
        io.execute {
            try {
                val prefix = sha256(videoId).substring(0, 4)
                val cats = URLEncoder.encode(JSONArray(categories.toList()).toString(), "UTF-8")
                val url = URL("https://sponsor.ajay.app/api/skipSegments/$prefix?categories=$cats&actionType=skip")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                val result = try {
                    if (conn.responseCode == 200) {
                        parse(conn.inputStream.bufferedReader().use { it.readText() }, videoId)
                    } else {
                        "[]" // 404 = không có đoạn nào
                    }
                } finally {
                    conn.disconnect()
                }
                synchronized(cache) { cache[key] = result }
                callback(result)
            } catch (_: Exception) {
                // Lỗi mạng: bỏ qua, không cache để lần sau thử lại
            }
        }
    }

    private fun parse(body: String, videoId: String): String {
        val out = JSONArray()
        val arr = JSONArray(body)
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            if (item.optString("videoID") != videoId) continue
            val segs = item.optJSONArray("segments") ?: continue
            for (j in 0 until segs.length()) {
                val seg = segs.getJSONObject(j).optJSONArray("segment") ?: continue
                if (seg.length() == 2) out.put(JSONArray().put(seg.getDouble(0)).put(seg.getDouble(1)))
            }
        }
        return out.toString()
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
