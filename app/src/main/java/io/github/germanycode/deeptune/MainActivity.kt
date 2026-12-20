package io.github.germanycode.deeptune

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

class MainActivity : Activity() {

    private lateinit var web: WebView

    // The notification buttons, the lock screen, the Xiaomi island, headphones and audio focus
    // changes all arrive here as commands for the page.
    private val cmdReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getStringExtra(PlaybackService.EXTRA_CMD)) {
                PlaybackService.CMD_PLAY -> js("window.__dtPlay && window.__dtPlay()")
                PlaybackService.CMD_PAUSE -> js("window.__dtPause && window.__dtPause()")
                PlaybackService.CMD_NEXT -> js("window.__dtNext && window.__dtNext()")
                PlaybackService.CMD_STOP -> {
                    js("window.__dtPause && window.__dtPause()")
                    stopService(Intent(this@MainActivity, PlaybackService::class.java))
                }
            }
        }
    }

    private fun js(code: String) = web.evaluateJavascript(code, null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0b0d10")
        window.navigationBarColor = Color.parseColor("#0b0d10")

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0b0d10"))
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val filter = IntentFilter(PlaybackService.ACTION_CMD)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(cmdReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(cmdReceiver, filter)
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun setPlaying(playing: Boolean, title: String) {
            runOnUiThread {
                try {
                    PlaybackService.update(this@MainActivity, playing, title)
                } catch (e: Exception) {
                    // Android can refuse to start the player while the app is in the background.
                    android.util.Log.w("DeepTune", "player service", e)
                }
            }
        }

        // Cover picture for the notification, lock screen and island, drawn by the page per mode.
        @JavascriptInterface
        fun setArt(pngBase64: String) {
            runOnUiThread { PlaybackService.setArtBase64(pngBase64) }
        }
    }

    // Keep the page awake when the app is in the background or the screen is off:
    // the WebView is never paused and is told it is still visible, so its timers keep scheduling music.
    override fun onPause() {
        super.onPause()
        web.dispatchWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onStop() {
        super.onStop()
        web.dispatchWindowVisibilityChanged(View.VISIBLE)
    }

    @Deprecated("Back keeps the music playing, like a music player")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    override fun onDestroy() {
        try { unregisterReceiver(cmdReceiver) } catch (_: Exception) {}
        stopService(Intent(this, PlaybackService::class.java))
        web.destroy()
        super.onDestroy()
    }
}
