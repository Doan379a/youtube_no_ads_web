package com.ytlite.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.ytlite.BuildConfig
import com.ytlite.R
import com.ytlite.adblock.ScriptRepository
import com.ytlite.data.Prefs
import com.ytlite.data.SleepTimer
import com.ytlite.web.WebViewHolder

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    class SettingsFragment : PreferenceFragmentCompat(), SharedPreferences.OnSharedPreferenceChangeListener {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)

            findPreference<Preference>(Prefs.KEY_VERSION)?.summary = BuildConfig.VERSION_NAME

            findPreference<ListPreference>(Prefs.KEY_SLEEP)?.apply {
                updateSleepSummary(this)
                setOnPreferenceChangeListener { pref, value ->
                    SleepTimer.set((value as String).toIntOrNull() ?: 0)
                    updateSleepSummary(pref as ListPreference)
                    false // không lưu giá trị
                }
            }

            findPreference<Preference>(Prefs.KEY_BATTERY)?.setOnPreferenceClickListener {
                requestIgnoreBatteryOptimizations()
                true
            }

            findPreference<Preference>(Prefs.KEY_UPDATE_SCRIPT)?.setOnPreferenceClickListener {
                updateScript()
                true
            }

            findPreference<Preference>(Prefs.KEY_CLEAR)?.setOnPreferenceClickListener {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                WebViewHolder.current?.clearCache(true)
                WebViewHolder.current?.clearHistory()
                WebViewHolder.scriptsDirty = true
                Toast.makeText(requireContext(), R.string.cleared, Toast.LENGTH_SHORT).show()
                true
            }
        }

        override fun onResume() {
            super.onResume()
            Prefs.prefs.registerOnSharedPreferenceChangeListener(this)
            findPreference<ListPreference>(Prefs.KEY_SLEEP)?.let { updateSleepSummary(it) }
        }

        override fun onPause() {
            Prefs.prefs.unregisterOnSharedPreferenceChangeListener(this)
            super.onPause()
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            if (key in Prefs.SCRIPT_KEYS) WebViewHolder.scriptsDirty = true
            if (key == Prefs.KEY_SCRIPT_URL) updateScript()
        }

        private fun updateScript() {
            val ctx = requireContext().applicationContext
            ScriptRepository.refreshRemote(ctx) { error ->
                val msg = when {
                    error != null -> ctx.getString(R.string.script_failed, error)
                    Prefs.scriptUrl.isEmpty() -> ctx.getString(R.string.script_removed)
                    else -> ctx.getString(R.string.script_updated)
                }
                if (error == null) WebViewHolder.scriptsDirty = true
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }

        private fun updateSleepSummary(pref: ListPreference) {
            val left = SleepTimer.remainingMinutes()
            pref.summary = if (left > 0) getString(R.string.sleep_remaining, left) else getString(R.string.sleep_off)
            pref.value = "0"
        }

        @SuppressLint("BatteryLife")
        private fun requestIgnoreBatteryOptimizations() {
            val ctx = requireContext()
            val pm = ctx.getSystemService(PowerManager::class.java)
            val intent = if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            } else {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            }
            runCatching { startActivity(intent) }
        }
    }
}
