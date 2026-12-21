package com.studio.sosmed

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Tab(val id: String, var title: String, val url: String, val profile: String)

class MainActivity : AppCompatActivity() {

    private val platforms = listOf(
        "YouTube" to "https://m.youtube.com",
        "YouTube Studio" to "https://studio.youtube.com",
        "TikTok" to "https://www.tiktok.com",
        "TikTok Studio" to "https://www.tiktok.com/tiktokstudio",
        "Instagram" to "https://www.instagram.com",
        "Facebook" to "https://m.facebook.com",
        "Meta Business Suite" to "https://business.facebook.com",
        "Threads" to "https://www.threads.net",
        "X (Twitter)" to "https://x.com",
        "MAX" to "https://web.max.ru",
        "Link sendiri..." to ""
    )

    private val tabs = mutableListOf<Tab>()
    private val webViews = mutableMapOf<String, WebView>()
    private var selectedId: String? = null

    private lateinit var tabBar: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var empty: TextView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val prefs by lazy { getSharedPreferences("studio", MODE_PRIVATE) }

    private val fileChooser =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val uris = WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)
            filePathCallback?.onReceiveValue(uris)
            filePathCallback = null
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111111"))
        }

        val barRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1B1B1B"))
        }
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(tabBar)
        barRow.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val plus = TextView(this).apply {
            text = "+"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setOnClickListener { showAddDialog() }
        }
        barRow.addView(plus, LinearLayout.LayoutParams(dp(52), dp(48)))
        root.addView(barRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))

        content = FrameLayout(this)
        empty = TextView(this).apply {
            text = "Tekan tombol + di kanan atas\nuntuk menambah TikTok, Instagram, YouTube, dll."
            setTextColor(Color.parseColor("#999999"))
            gravity = Gravity.CENTER
            textSize = 16f
        }
        content.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = webViews[selectedId]
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        load()
        val start = tabs.find { it.id == selectedId }?.id ?: tabs.firstOrNull()?.id
        select(start)
    }

    // ---------- Tab management ----------

    private fun showAddDialog() {
        AlertDialog.Builder(this)
            .setTitle("Tambah tab")
            .setItems(platforms.map { it.first }.toTypedArray()) { _, i ->
                val (name, url) = platforms[i]
                if (url.isEmpty()) askCustomUrl() else askAccountName(name, url)
            }
            .show()
    }

    private fun askCustomUrl() {
        val input = EditText(this).apply { hint = "contoh: https://situs.com" }
        AlertDialog.Builder(this)
            .setTitle("Alamat situs")
            .setView(input)
            .setPositiveButton("Lanjut") { _, _ ->
                var u = input.text.toString().trim()
                if (u.isNotEmpty()) {
                    if (!u.startsWith("http")) u = "https://$u"
                    askAccountName("Situs", u)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun askAccountName(platform: String, url: String) {
        val input = EditText(this).apply { hint = "Nama akun (boleh kosong)" }
        AlertDialog.Builder(this)
            .setTitle("Nama untuk tab $platform")
            .setMessage("Tiap tab punya login sendiri, jadi kamu bisa punya beberapa akun dari platform yang sama.")
            .setView(input)
            .setPositiveButton("Buka") { _, _ ->
                val acct = input.text.toString().trim()
                val title = if (acct.isEmpty()) platform else "$platform · $acct"
                val id = UUID.randomUUID().toString().take(8)
                tabs.add(Tab(id, title, url, "p_$id"))
                select(id)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showTabMenu(tab: Tab) {
        AlertDialog.Builder(this)
            .setTitle(tab.title)
            .setItems(arrayOf("Muat ulang", "Ganti nama", "Tutup tab (logout)")) { _, i ->
                when (i) {
                    0 -> webViews[tab.id]?.reload()
                    1 -> rename(tab)
                    2 -> closeTab(tab)
                }
            }
            .show()
    }

    private fun rename(tab: Tab) {
        val input = EditText(this).apply { setText(tab.title) }
        AlertDialog.Builder(this)
            .setTitle("Ganti nama")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) tab.title = t
                refreshBar(); save()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun closeTab(tab: Tab) {
        webViews.remove(tab.id)?.let {
            content.removeView(it)
            it.destroy()
        }
        tabs.remove(tab)
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().deleteProfile(tab.profile)
            }
        } catch (e: Exception) { /* abaikan */ }
        select(tabs.lastOrNull()?.id)
    }

    private fun select(id: String?) {
        selectedId = id
        val tab = tabs.find { it.id == id }
        if (tab != null && !webViews.containsKey(tab.id)) {
            val wv = createWebView(tab)
            webViews[tab.id] = wv
            content.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        webViews.forEach { (k, v) -> v.visibility = if (k == id) View.VISIBLE else View.GONE }
        progress.visibility = View.GONE
        empty.visibility = if (tabs.isEmpty()) View.VISIBLE else View.GONE
        refreshBar()
        save()
    }

    private fun refreshBar() {
        tabBar.removeAllViews()
        tabs.forEach { tabBar.addView(chip(it)) }
    }

    private fun chip(tab: Tab): TextView {
        val sel = tab.id == selectedId
        return TextView(this).apply {
            text = tab.title
            textSize = 14f
            maxLines = 1
            setTextColor(if (sel) Color.WHITE else Color.parseColor("#BBBBBB"))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor(if (sel) "#3B5BDB" else "#2A2A2A"))
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(4), dp(6), dp(4), dp(6))
            layoutParams = lp
            setOnClickListener { select(tab.id) }
            setOnLongClickListener { showTabMenu(tab); true }
        }
    }

    // ---------- WebView ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: Tab): WebView {
        val wv = WebView(this)

        // Sesi/cookie terpisah per tab
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile(tab.profile)
                WebViewCompat.setProfile(wv, tab.profile)
            }
        } catch (e: Exception) { /* pakai sesi bersama bila tidak didukung */ }

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.scheme ?: return true
                return !(s == "http" || s == "https")
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                if (webViews[selectedId] === view) {
                    progress.progress = p
                    progress.visibility = if (p < 100) View.VISIBLE else View.GONE
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    fileChooser.launch(params.createIntent())
                    true
                } catch (e: Exception) {
                    filePathCallback = null
                    false
                }
            }
        }

        wv.loadUrl(tab.url)
        return wv
    }

    // ---------- Simpan / muat ----------

    private fun save() {
        val arr = JSONArray()
        tabs.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url).put("profile", it.profile))
        }
        prefs.edit().putString("tabs", arr.toString()).putString("sel", selectedId).apply()
    }

    private fun load() {
        val s = prefs.getString("tabs", null) ?: return
        try {
            val arr = JSONArray(s)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                tabs.add(Tab(o.getString("id"), o.getString("title"), o.getString("url"), o.getString("profile")))
            }
            selectedId = prefs.getString("sel", null)
        } catch (e: Exception) { tabs.clear() }
    }

    override fun onPause() { super.onPause(); webViews.values.forEach { it.onPause() } }
    override fun onResume() { super.onResume(); webViews.values.forEach { it.onResume() } }
    override fun onDestroy() { webViews.values.forEach { it.destroy() }; super.onDestroy() }
}
