package com.example.staynote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.ByteArrayInputStream
import org.json.JSONObject

/**
 * StayNote: a full-screen WebView that serves the app from the files in
 * assets/staynote/ (no internet needed to open it), plus native reminders.
 */
class MainActivity : ComponentActivity() {

    companion object {
        // The web app is served from this made-up https address by shouldInterceptRequest below.
        const val HOST = "appassets.androidplatform.net"
    }

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingNoteId: String? = null
    private var pageReady = false

    private val chooser =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#FBE4EF"))
        web = WebView(this)
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        // Keep the page clear of the status bar, navigation bar, camera cut-out and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true      // also enables IndexedDB, where notes are stored
        s.allowFileAccess = false
        s.allowContentAccess = true

        web.addJavascriptInterface(NativeBridge(this), "StayNoteNative")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                return serveAsset(request?.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                if (uri.host == HOST) return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (e: Exception) {
                    // no app can open this link; ignore
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                pageReady = true
                val id = pendingNoteId
                if (id != null) {
                    pendingNoteId = null
                    openNote(id)
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    chooser.launch(fileChooserParams!!.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback?.onReceiveValue(null)
                    fileCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript(
                    "(window.staynoteBack && window.staynoteBack()) === true"
                ) { result ->
                    if (result != "true") moveTaskToBack(true)
                }
            }
        })

        ReminderScheduler.ensureChannel(this)
        askNotificationsOnce()
        handleIntent(intent)
        web.loadUrl("https://$HOST/index.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val id = intent?.getStringExtra("nid")
        if (id.isNullOrEmpty()) return
        if (pageReady) openNote(id) else pendingNoteId = id
    }

    private fun openNote(id: String) {
        web.evaluateJavascript(
            "window.staynoteOpen && window.staynoteOpen(" + JSONObject.quote(id) + ")",
            null
        )
    }

    /** Called from the web app's "Allow notifications" button. */
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun askNotificationsOnce() {
        val prefs = getSharedPreferences("staynote_prefs", MODE_PRIVATE)
        if (!prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply()
            askNotifications()
        }
    }

    private fun serveAsset(uri: Uri?): WebResourceResponse? {
        if (uri == null || uri.host != HOST) return null
        var path = uri.path ?: "/"
        if (path == "/" || path.isEmpty()) path = "/index.html"
        if (path.contains("..")) return notFound()
        return try {
            WebResourceResponse(mimeFor(path), "utf-8", assets.open("staynote$path"))
        } catch (e: Exception) {
            notFound()
        }
    }

    private fun notFound(): WebResourceResponse =
        WebResourceResponse(
            "text/plain", "utf-8", 404, "Not Found",
            emptyMap(), ByteArrayInputStream(ByteArray(0))
        )

    private fun mimeFor(path: String): String {
        val p = path.lowercase()
        return when {
            p.endsWith(".html") -> "text/html"
            p.endsWith(".js") -> "application/javascript"
            p.endsWith(".json") || p.endsWith(".webmanifest") -> "application/json"
            p.endsWith(".png") -> "image/png"
            p.endsWith(".jpg") || p.endsWith(".jpeg") -> "image/jpeg"
            p.endsWith(".svg") -> "image/svg+xml"
            p.endsWith(".css") -> "text/css"
            p.endsWith(".woff2") -> "font/woff2"
            p.endsWith(".txt") -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        web.destroy()
        super.onDestroy()
    }
}
