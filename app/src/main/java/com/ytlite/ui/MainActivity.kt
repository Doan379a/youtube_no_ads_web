package com.ytlite.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.ytlite.R
import com.ytlite.data.Prefs
import com.ytlite.playback.PlaybackService
import com.ytlite.web.BgWebView
import com.ytlite.web.UrlResolver
import com.ytlite.web.WebViewHolder

@UnstableApi
class MainActivity : AppCompatActivity(), WebViewHolder.UiHost {

    private lateinit var root: View
    private lateinit var webContainer: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var btnSettings: ImageButton
    private lateinit var webView: BgWebView

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var inPip = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        webContainer = findViewById(R.id.web_container)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
        progress = findViewById(R.id.progress)
        btnSettings = findViewById(R.id.btn_settings)
        btnSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        setupFloatButtonDrag()

        applySystemBarAppearance()
        setupInsets()
        attachWebView()

        val deepLink = UrlResolver.fromIntent(intent)
        when {
            deepLink != null -> webView.loadUrl(deepLink)
            webView.url == null -> webView.loadUrl(UrlResolver.HOME)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> customViewCallback?.onCustomViewHidden() ?: onHideCustomView()
                    webView.canGoBack() -> webView.goBack()
                    else -> moveTaskToBack(true) // giữ app sống để tiếp tục phát nền
                }
            }
        })

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun attachWebView() {
        webView = WebViewHolder.obtain(this)
        WebViewHolder.ui = this
        webContainer.addView(
            webView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        UrlResolver.fromIntent(intent)?.let { webView.loadUrl(it) }
    }

    override fun onStart() {
        super.onStart()
        setPauseLock(inPip)
        // Kết nối MediaController → khởi động PlaybackService (thông báo + phát nền)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
    }

    override fun onResume() {
        super.onResume()
        WebViewHolder.ui = this
        webView.onResume()
        webView.resumeTimers()
        if (WebViewHolder.scriptsDirty) WebViewHolder.reinstallScriptsAndReload()
        updateFloatButton()
    }

    override fun onStop() {
        super.onStop()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        // Tắt phát nền → dừng video khi rời app (trừ khi đang PiP)
        if (!Prefs.bgPlay && !inPip) WebViewHolder.commands.pause() else setPauseLock(true)
    }

    /** Chặn YouTube tự pause khi app ở nền / PiP (xem ytl.lock trong core.js). */
    private fun setPauseLock(locked: Boolean) {
        WebViewHolder.eval("window.__ytl&&__ytl.lock&&__ytl.lock($locked)")
    }

    override fun onDestroy() {
        if (customView != null) onHideCustomView()
        webContainer.removeView(webView)
        WebViewHolder.detach(this)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ PiP

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val player = WebViewHolder.player
        if (Prefs.autoPip && player.hasMedia && player.isPlaying && !player.info.isAd) {
            setPauseLock(true)
            enterPip()
        }
    }

    private fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        WebViewHolder.eval("window.__ytl&&__ytl.pip(${isInPictureInPictureMode})")
        updateFloatButton()
        // Đóng cửa sổ PiP (bấm X) → activity ở trạng thái CREATED → dừng video như app YouTube
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) {
            WebViewHolder.commands.pause()
        } else {
            setPauseLock(isInPictureInPictureMode || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
    }

    // ------------------------------------------------------------------ UiHost

    override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        customView = view
        customViewCallback = callback
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        fullscreenContainer.isVisible = true
        updateFloatButton()
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (!inPip) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    override fun onHideCustomView() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.isVisible = false
        customView = null
        customViewCallback = null
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        updateFloatButton()
    }

    override fun onProgress(progress: Int) {
        this.progress.progress = progress
        this.progress.isVisible = progress in 1..99
    }

    override fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
        }
    }

    override fun onWebViewLost() {
        // Renderer chết → tạo lại toàn bộ Activity với WebView mới
        recreate()
    }

    // ------------------------------------------------------------------ UI helpers

    /** Nút cài đặt nổi kéo thả được, vị trí được nhớ lại. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatButtonDrag() {
        val sp = getPreferences(MODE_PRIVATE)
        btnSettings.translationX = sp.getFloat("fab_x", 0f)
        btnSettings.translationY = sp.getFloat("fab_y", 0f)
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        var dragging = false
        btnSettings.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startTx = v.translationX; startTy = v.translationY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        val parent = v.parent as View
                        // Giới hạn trong màn hình (nút mặc định nằm góc dưới phải)
                        v.translationX = (startTx + dx).coerceIn(-(v.left.toFloat()), (parent.width - v.right).toFloat())
                        v.translationY = (startTy + dy).coerceIn(-(v.top.toFloat()), (parent.height - v.bottom).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        sp.edit().putFloat("fab_x", v.translationX).putFloat("fab_y", v.translationY).apply()
                    } else {
                        v.performClick()
                    }
                }
            }
            true
        }
    }

    private fun updateFloatButton() {
        btnSettings.isVisible = Prefs.floatButton && customView == null && !inPip
    }

    private fun setupInsets() {
        val baseBottomMargin = (btnSettings.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            webContainer.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            progress.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top }
            btnSettings.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = baseBottomMargin + bars.bottom
            }
            insets
        }
    }

    private fun applySystemBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarAppearance()
    }
}
