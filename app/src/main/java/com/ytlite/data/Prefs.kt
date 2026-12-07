package com.ytlite.data

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.ytlite.R

object Prefs {
    const val KEY_ADBLOCK = "adblock"
    const val KEY_SPONSORBLOCK = "sponsorblock"
    const val KEY_SB_CATEGORIES = "sb_categories"
    const val KEY_BG_PLAY = "background_play"
    const val KEY_AUTO_PIP = "auto_pip"
    const val KEY_FLOAT_BUTTON = "float_button"
    const val KEY_SLEEP = "sleep_timer"
    const val KEY_BATTERY = "battery_opt"
    const val KEY_SCRIPT_URL = "remote_script_url"
    const val KEY_UPDATE_SCRIPT = "update_script"
    const val KEY_CLEAR = "clear_data"
    const val KEY_VERSION = "version"

    /** Các key mà khi đổi cần cài lại script + reload trang. */
    val SCRIPT_KEYS = setOf(KEY_ADBLOCK, KEY_SPONSORBLOCK, KEY_BG_PLAY)

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        PreferenceManager.setDefaultValues(context, R.xml.preferences, false)
        sp = PreferenceManager.getDefaultSharedPreferences(context)
    }

    val prefs: SharedPreferences get() = sp

    val adblock: Boolean get() = sp.getBoolean(KEY_ADBLOCK, true)
    val sponsorBlock: Boolean get() = sp.getBoolean(KEY_SPONSORBLOCK, true)
    val sbCategories: Set<String>
        get() = sp.getStringSet(KEY_SB_CATEGORIES, null)
            ?: setOf("sponsor", "selfpromo", "interaction")
    val bgPlay: Boolean get() = sp.getBoolean(KEY_BG_PLAY, true)
    val autoPip: Boolean get() = sp.getBoolean(KEY_AUTO_PIP, true)
    val floatButton: Boolean get() = sp.getBoolean(KEY_FLOAT_BUTTON, true)
    val scriptUrl: String get() = sp.getString(KEY_SCRIPT_URL, "").orEmpty().trim()
}
