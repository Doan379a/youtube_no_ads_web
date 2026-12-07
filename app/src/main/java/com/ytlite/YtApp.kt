package com.ytlite

import android.app.Application
import com.ytlite.adblock.ScriptRepository
import com.ytlite.data.Prefs

class YtApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        // Tải lại script bổ sung (nếu có cấu hình URL) mỗi lần mở app.
        ScriptRepository.refreshRemote(this, null)
    }

    companion object {
        lateinit var instance: YtApp
            private set
    }
}
