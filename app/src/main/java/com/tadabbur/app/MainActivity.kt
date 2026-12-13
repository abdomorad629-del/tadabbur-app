package com.tadabbur.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.webkit.WebViewAssetLoader

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun askNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            runOnUiThread { try { askNotif.launch(Manifest.permission.POST_NOTIFICATIONS) } catch (e: Exception) { } }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)

        // الملفات من assets بتتحمّل على https عشان fetch و IndexedDB و Service Worker يشتغلوا
        val loader = WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                allowFileAccess = false
            }
            webViewClient = object : WebViewClient() {
                // أي رابط برّه التطبيق (واتساب، إيميل، تيليجرام...) يتفتح في التطبيق المناسب
                private fun external(u: Uri): Boolean {
                    if (u.host == "appassets.androidplatform.net") return false
                    // واتساب: افتح العادي الأول (com.whatsapp)، ولو مش موجود افتح البيزنس، بدل ما أندرويد يختار لوحده
                    val h = u.host ?: ""
                    if (h == "wa.me" || h == "api.whatsapp.com" || u.scheme == "whatsapp") {
                        for (pkg in arrayOf("com.whatsapp", "com.whatsapp.w4b")) {
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, u).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                return true
                            } catch (e: Exception) { }
                        }
                    }
                    try { startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                    return true
                }
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = external(r.url)
                @Suppress("OVERRIDE_DEPRECATION")
                override fun shouldOverrideUrlLoading(v: WebView, url: String): Boolean = external(Uri.parse(url))

                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(r.url)

                // لو عملية الـWebView وقعت (ضغط ذاكرة) نعيد فتح الشاشة بدل ما التطبيق يقفل
                @android.annotation.TargetApi(26)
                override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                    runOnUiThread { recreate() }
                    return true
                }
            }
            // خلّي عملية الـWebView بأعلى أولوية حتى لو التطبيق في الخلفية والشاشة مقفولة
            if (Build.VERSION.SDK_INT >= 26) setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            addJavascriptInterface(MediaBridge(this@MainActivity), "AndroidMedia")
        }
        setContentView(web)

        // أندرويد 5/6: لو الـWebView قديم، اطلب تحديثه من المتجر
        val chrome = Regex("Chrome/(\\d+)").find(web.settings.userAgentString)?.groupValues?.get(1)?.toIntOrNull() ?: 999
        if (chrome < 70) android.app.AlertDialog.Builder(this)
            .setTitle("محتاج تحديث")
            .setMessage("حدّث Android System WebView من متجر Play عشان التطبيق يشتغل صح.")
            .setPositiveButton("فتح المتجر") { _, _ ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))) } catch (e: Exception) {}
            }
            .setNegativeButton("إغلاق", null).show()

        MediaHub.send = { cmd ->
            runOnUiThread { web.evaluateJavascript("window.nativeMediaCmd&&nativeMediaCmd('$cmd')", null) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
            }
        })

        if (savedInstanceState == null) web.loadUrl("https://appassets.androidplatform.net/index.html")
        else web.restoreState(savedInstanceState)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); web.saveState(out) }

    // مقصود: مفيش web.onPause() ولا pauseTimers() عشان الصوت يكمّل والشاشة مقفولة

    override fun onDestroy() {
        MediaHub.send = null
        if (isFinishing) stopService(Intent(this, PlaybackService::class.java))
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }
}
