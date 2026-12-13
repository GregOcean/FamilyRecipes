package com.familyrecipes.android.ui.settings

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.familyrecipes.android.R
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.design.UiStrings
import org.json.JSONArray
import org.json.JSONObject

/** 烹饪指南：整合「新手入门」与「进阶教程」双栏切换，使用离线安全 HTML 内容。 */
class LearningActivity : AppCompatActivity() {
    private var web: WebView? = null
    private var currentSection: String = "beginner"

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        currentSection = state?.getString("section") ?: intent.getStringExtra("section") ?: "beginner"
        val chapters = JSONArray(assets.open("learning/index.json").bufferedReader().use { it.readText() })
        val english = UiStrings.isEnglish()
        fun title(chapter: JSONObject) =
            if (english) chapter.optString("title_en", chapter.getString("title")) else chapter.getString("title")
        fun file(chapter: JSONObject) =
            if (english) chapter.optString("file_en", chapter.getString("file")) else chapter.getString("file")

        val chapterFile = intent.getStringExtra("chapter")
        val chapterTitle = intent.getStringExtra("chapter_title")
        val root = Ui.box(this)
        val top = Ui.row(this)
        top.addView(Ui.back(this) { finish() })

        if (chapterFile != null && (0 until chapters.length()).any {
                file(chapters.getJSONObject(it)) == chapterFile || chapters.getJSONObject(it).getString("file") == chapterFile
            }) {
            top.addView(
                Ui.text(this, chapterTitle?.takeIf { it.isNotBlank() } ?: getString(R.string.menu_guide), 19f, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            root.addView(top)
            web = WebView(this).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url
                        if (request.isForMainFrame && request.hasGesture() && url.scheme == "https") {
                            runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
                        }
                        return true
                    }
                }
                loadUrl("file:///android_asset/learning/$chapterFile")
            }
            root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            setContentView(root)
            return
        }

        top.addView(Ui.text(this, getString(R.string.menu_guide), 20f, true), LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(top)

        // 顶部双栏切换：新手入门 | 进阶教程
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                setColor(Ui.surface)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Ui.outline)
            }
        }
        val tabButtons = mutableMapOf<String, TextView>()
        val listHost = Ui.box(this, 0)

        fun renderSection() {
            tabButtons.forEach { (key, btn) ->
                val active = key == currentSection
                btn.setTextColor(if (active) Ui.onBlue else Ui.muted)
                btn.background = GradientDrawable().apply {
                    cornerRadius = dp(11).toFloat()
                    setColor(if (active) Ui.blue else Color.TRANSPARENT)
                }
            }
            listHost.removeAllViews()
            val items = mutableListOf<JSONObject>()
            for (i in 0 until chapters.length()) {
                val c = chapters.getJSONObject(i)
                if (c.getString("section") == currentSection) items.add(c)
            }
            val group = Ui.groupCard(this)
            items.forEachIndexed { idx, chapter ->
                val t = title(chapter)
                val f = file(chapter)
                group.addView(
                    Ui.groupRow(
                        this,
                        "${idx + 1}. $t",
                        "",
                        if (currentSection == "advanced") R.drawable.ic_trophy_outline else R.drawable.ic_recipe_open_book,
                        showDivider = idx < items.lastIndex
                    ) {
                        startActivity(
                            Intent(this, LearningActivity::class.java)
                                .putExtra("section", currentSection)
                                .putExtra("chapter", f)
                                .putExtra("chapter_title", t)
                        )
                    }
                )
            }
            listHost.addView(group)
        }

        listOf(
            "beginner" to getString(R.string.learning_beginner),
            "advanced" to getString(R.string.learning_advanced)
        ).forEach { (key, label) ->
            val btn = Ui.text(this, label, 14f, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (currentSection != key) {
                        currentSection = key
                        renderSection()
                    }
                }
            }
            tabButtons[key] = btn
            tabBar.addView(btn, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(tabBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(12) })
        root.addView(Ui.scroll(this, listHost), LinearLayout.LayoutParams(-1, 0, 1f))
        renderSection()
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("section", currentSection)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        web?.destroy()
        super.onDestroy()
    }
}
