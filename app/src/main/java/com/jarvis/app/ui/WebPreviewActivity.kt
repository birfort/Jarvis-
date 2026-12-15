package com.jarvis.app.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.jarvis.app.media.MediaGeneratorEngine

/**
 * Предпросмотр сайта на WebView: переключатель вьюпорта (мобильный 390 / десктоп 1280), исходный код,
 * экспорт index.html и .zip в «Загрузки» и меню «Поделиться».
 */
class WebPreviewActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var sourceScroll: ScrollView
    private var slug = ""
    private var html = ""
    private var width = 390
    private var showSource = false

    companion object {
        fun start(ctx: Context, slug: String) {
            ctx.startActivity(Intent(ctx, WebPreviewActivity::class.java).putExtra("slug", slug).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        slug = intent.getStringExtra("slug").orEmpty()
        val file = SiteStore.htmlFile(this, slug)
        if (slug.isBlank() || !file.exists()) {
            Toast.makeText(this, "Сайт не найден.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        html = file.readText()

        val bg = Color.parseColor("#07060C")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            ins
        }

        val bar = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(row)
        row.addView(chip("Мобильный 390") { setWidth(390) })
        row.addView(chip("Десктоп 1280") { setWidth(1280) })
        row.addView(chip("Код") { toggleSource() })
        row.addView(chip("HTML") { toast(SiteExport.saveToDownloads(this, html)) })
        row.addView(chip("ZIP") { saveZip() })
        row.addView(chip("Поделиться") { shareDialog() })
        row.addView(chip("Закрыть") { finish() })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val frame = FrameLayout(this)
        web = WebView(this).apply {
            setBackgroundColor(bg)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val scheme = u.scheme.orEmpty()
                    if (scheme == "about" || scheme == "data" || u.host == "preview.jarvis.local") return false
                    if (scheme == "http" || scheme == "https" || scheme == "tel" || scheme == "mailto") {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, u))
                        } catch (_: Exception) {
                        }
                    }
                    return true
                }
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        sourceScroll = ScrollView(this).apply {
            visibility = View.GONE
            setBackgroundColor(bg)
        }
        val tv = TextView(this).apply {
            text = html
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#E6E1FF"))
            setPadding(dp(12), dp(8), dp(12), dp(24))
        }
        sourceScroll.addView(tv)
        frame.addView(sourceScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        reload()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.stopLoading()
            web.destroy()
        }
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun chip(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#26122F"))
            setStroke(dp(1), Color.parseColor("#8B5CF6"))
        }
        minHeight = 0
        minimumHeight = dp(36)
        setPadding(dp(14), 0, dp(14), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) }
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun withViewport(src: String, w: Int): String {
        val tag = "<meta name=\"viewport\" content=\"width=$w, initial-scale=1\">"
        val cleaned = src.replace(Regex("<meta[^>]+name=[\"']viewport[\"'][^>]*>", RegexOption.IGNORE_CASE), "")
        val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
        val m = head.find(cleaned) ?: return tag + cleaned
        val at = m.range.last + 1
        return cleaned.substring(0, at) + tag + cleaned.substring(at)
    }

    private fun reload() {
        val page = SiteStore.previewHtml(this, slug, html)
        web.loadDataWithBaseURL("https://preview.jarvis.local/", withViewport(page, width), "text/html", "utf-8", null)
    }

    private fun setWidth(w: Int) {
        width = w
        showSource = false
        sourceScroll.visibility = View.GONE
        reload()
    }

    private fun toggleSource() {
        showSource = !showSource
        sourceScroll.visibility = if (showSource) View.VISIBLE else View.GONE
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun saveZip() {
        val zip = SiteStore.zipForClient(this, slug, html)
        if (zip == null) {
            toast("Не удалось собрать архив.")
            return
        }
        val saved = MediaGeneratorEngine.saveToPublic(this, zip, "${slug.ifBlank { "site" }}_${System.currentTimeMillis()}.zip", "application/zip", "Download")
        toast(if (saved.isBlank()) "Не удалось сохранить в «Загрузки». Используйте «Поделиться»." else "Сохранено: $saved")
    }

    private fun shareDialog() {
        AlertDialog.Builder(this)
            .setTitle("Поделиться")
            .setItems(arrayOf("Код страницы (текст)", "ZIP-архив")) { _, which ->
                if (which == 0) {
                    SiteExport.share(this, html)
                } else {
                    val zip = SiteStore.zipForClient(this, slug, html)
                    if (zip != null) SiteExport.shareZip(this, zip) else toast("Не удалось собрать архив.")
                }
            }
            .show()
    }
}
