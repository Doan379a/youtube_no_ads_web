package com.ytlite.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ytlite.web.WebViewHolder

/** Hẹn giờ dừng phát. Sống theo process (không cần lưu). */
object SleepTimer {
    private val handler = Handler(Looper.getMainLooper())
    private var endAt = 0L
    private val fire = Runnable {
        endAt = 0L
        WebViewHolder.commands.pause()
    }

    fun set(minutes: Int) {
        handler.removeCallbacks(fire)
        if (minutes <= 0) {
            endAt = 0L
            return
        }
        val ms = minutes * 60_000L
        endAt = SystemClock.elapsedRealtime() + ms
        handler.postDelayed(fire, ms)
    }

    /** Số phút còn lại (làm tròn lên), 0 nếu không hẹn giờ. */
    fun remainingMinutes(): Int {
        if (endAt == 0L) return 0
        val left = endAt - SystemClock.elapsedRealtime()
        return if (left <= 0) 0 else ((left + 59_999) / 60_000).toInt()
    }
}
