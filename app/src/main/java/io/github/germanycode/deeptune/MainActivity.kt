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

    // The notification's pause button and the lock screen send this broadcast.
    private val pauseReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            web.evaluateJavascript("window.__dtPause && window.__dtPause()", null)
        }
    }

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

        val filter = IntentFilter(PlaybackService.ACTION_PAUSE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pauseReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(pauseReceiver, filter)
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun setPlaying(playing: Boolean, title: String) {
            runOnUiThread {
                val intent = Intent(this@MainActivity, PlaybackService::class.java)
                if (playing) {
                    intent.putExtra(PlaybackService.EXTRA_TITLE, title)
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
                } else {
                    stopService(intent)
                }
            }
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
        try { unregisterReceiver(pauseReceiver) } catch (_: Exception) {}
        stopService(Intent(this, PlaybackService::class.java))
        web.destroy()
        super.onDestroy()
    }
}
