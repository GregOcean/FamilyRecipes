package com.familyrecipes.android.ui.settings

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.ui.profile.ProfileFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 真正的多账号切换页：
 * - 自动列出本机登录过的全部账号（保留邮箱与用户名）；
 * - 会话仍有效的历史账号点击即可「一键秒切」，无需重输邮箱密码；
 * - 已退登或会话已过期的历史账号，点击自动展开下方登录框并自动填入邮箱地址；
 * - 支持「＋ 登录或注册其他账号」及移除本机历史记录。
 */
class AccountSwitchActivity : AppCompatActivity() {

    private lateinit var accountsHost: LinearLayout
    private lateinit var formHost: FrameLayout
    private lateinit var addOtherBtn: View
    private var showingForm = false
    private var switchingBusy = false

    private val probeClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showingForm = savedInstanceState?.getBoolean("showing_form") ?: false

        val outer = Ui.box(this)
        val top = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(Ui.back(this) { finish() })
        top.addView(
            Ui.text(this, getString(R.string.switch_account), 21f, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        outer.addView(top)

        val scrollBody = Ui.box(this, 0)

        accountsHost = Ui.box(this, 0)
        scrollBody.addView(accountsHost)

        addOtherBtn = Ui.button(this, getString(R.string.account_switch_other_btn), false) {
            revealLoginForm(prefillEmail = "")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            }
        }
        scrollBody.addView(addOtherBtn)

        formHost = FrameLayout(this).apply {
            id = R.id.fragment_container
            visibility = if (showingForm) View.VISIBLE else View.GONE
        }
        scrollBody.addView(formHost, LinearLayout.LayoutParams(-1, -2))

        outer.addView(Ui.scroll(this, scrollBody), LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(outer)

        val savedAccounts = PreferenceManager.getSavedAccounts()
        if (savedAccounts.size <= 1 && !showingForm) {
            // 如果本机目前只有当前这 1 个账号，直接同时展开下方“登录其他账号”表单，省去多点一次
            revealLoginForm(prefillEmail = "")
        }
        renderSavedAccounts()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("showing_form", showingForm)
        super.onSaveInstanceState(outState)
    }

    private fun renderSavedAccounts() {
        accountsHost.removeAllViews()
        val saved = PreferenceManager.getSavedAccounts()
        if (saved.isEmpty()) return

        accountsHost.addView(Ui.sectionHeader(this, getString(R.string.account_switch_saved_heading)))
        val currentId = if (PreferenceManager.isLoggedIn()) PreferenceManager.userId else -1L

        saved.forEach { acc ->
            val isCurrent = acc.userId > 0 && acc.userId == currentId
            val hasToken = !acc.token.isNullOrBlank()

            val card = Ui.card(this).apply {
                setPadding(dp(14), dp(12), dp(10), dp(12))
                background = GradientDrawable().apply {
                    setColor(if (isCurrent) Ui.pale else Ui.surface)
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(if (isCurrent) 2 else 1), if (isCurrent) Ui.blue else Ui.outline)
                }
                isClickable = !isCurrent
                isFocusable = !isCurrent
                if (!isCurrent) {
                    setOnClickListener { onAccountClicked(acc) }
                }
            }

            val row = Ui.row(this).apply { gravity = Gravity.CENTER_VERTICAL }

            // 圆形首字母头像徽章
            val initial = (acc.username.firstOrNull() ?: acc.email.firstOrNull() ?: 'U').uppercaseChar().toString()
            val avatarBadge = TextView(this).apply {
                text = initial
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(Ui.onBlue)
                paint.isFakeBoldText = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isCurrent) Ui.blue else Ui.primaryDark)
                }
            }
            row.addView(avatarBadge, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) })

            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply {
                text = acc.username.ifBlank { acc.email.substringBefore('@').ifBlank { "#${acc.userId}" } }
                textSize = 16f
                setTextColor(Ui.ink)
                paint.isFakeBoldText = true
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (acc.email.isNotBlank()) {
                info.addView(TextView(this).apply {
                    text = acc.email
                    textSize = 12.5f
                    setTextColor(Ui.muted)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            val statusTag = TextView(this).apply {
                text = getString(
                    when {
                        isCurrent -> R.string.account_switch_current_badge
                        hasToken -> R.string.account_switch_instant_badge
                        else -> R.string.account_switch_relogin_badge
                    }
                )
                textSize = 11.5f
                paint.isFakeBoldText = true
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setTextColor(if (hasToken && !isCurrent) Ui.onBlue else Ui.primaryDark)
                background = GradientDrawable().apply {
                    setColor(if (hasToken && !isCurrent) Ui.blue else Ui.surfaceAlt)
                    cornerRadius = dp(12).toFloat()
                }
            }
            row.addView(statusTag, LinearLayout.LayoutParams(-2, -2))

            if (!isCurrent) {
                val removeBtn = TextView(this).apply {
                    text = "✕"
                    textSize = 14f
                    setTextColor(Ui.muted)
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(6), dp(6))
                    setOnClickListener {
                        val label = acc.email.ifBlank { acc.username }
                        MaterialAlertDialogBuilder(this@AccountSwitchActivity)
                            .setMessage(getString(R.string.account_switch_remove_confirm, label))
                            .setPositiveButton(R.string.delete) { _, _ ->
                                PreferenceManager.removeSavedAccount(acc.userId, acc.email)
                                renderSavedAccounts()
                            }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                }
                row.addView(removeBtn, LinearLayout.LayoutParams(-2, -2))
            }

            card.addView(row)
            accountsHost.addView(card)
        }
    }

    private fun onAccountClicked(acc: PreferenceManager.SavedAccount) {
        if (switchingBusy) return
        val tok = acc.token?.takeIf { it.isNotBlank() }
        if (tok == null) {
            revealLoginForm(prefillEmail = acc.email.ifBlank { acc.username })
            return
        }
        // 先快速校验该历史账号的 token 是否仍然有效：有效则一键秒切，若已在别处改密失效则自动填入邮箱让用户输密码
        switchingBusy = true
        lifecycleScope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    runCatching {
                        val url = PreferenceManager.baseUrl.trimEnd('/') + "/api/auth/me"
                        val req = Request.Builder().url(url).header("Authorization", "Bearer $tok").get().build()
                        probeClient.newCall(req).execute().use { it.code }
                    }.getOrDefault(0)
                }
                if (status == 401) {
                    PreferenceManager.clearSavedAccountToken(acc.userId)
                    renderSavedAccounts()
                    revealLoginForm(prefillEmail = acc.email.ifBlank { acc.username })
                } else {
                    // 200 或离线网络暂不可达时，直接激活本地会话
                    PreferenceManager.switchToSavedAccount(acc)
                    Toast.makeText(
                        this@AccountSwitchActivity,
                        getString(R.string.account_switched_toast, acc.username.ifBlank { acc.email }),
                        Toast.LENGTH_SHORT
                    ).show()
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                switchingBusy = false
            }
        }
    }

    private fun revealLoginForm(prefillEmail: String) {
        showingForm = true
        formHost.visibility = View.VISIBLE
        addOtherBtn.visibility = View.GONE
        val existing = supportFragmentManager.findFragmentByTag("switch_account") as? ProfileFragment
        if (existing != null) {
            existing.applyPrefillAccount(prefillEmail)
        } else {
            supportFragmentManager.beginTransaction()
                .replace(
                    R.id.fragment_container,
                    ProfileFragment().apply {
                        arguments = Bundle().apply {
                            putBoolean("switch_account", true)
                            if (prefillEmail.isNotBlank()) putString("prefill_email", prefillEmail)
                        }
                    },
                    "switch_account"
                )
                .commitNow()
        }
    }
}
