package com.familyrecipes.android.ui.profile

import com.familyrecipes.android.ui.design.UiStrings
import androidx.core.widget.doAfterTextChanged
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.Ui.dp
import com.familyrecipes.android.R
import android.widget.*
import android.content.Intent
import com.familyrecipes.android.ui.recipe.RecipeCollectionActivity
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.FragmentProfileBinding
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * 我的Fragment - 整合登录和个人信息
 */
class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!
    
    // 登录/注册模式标志
    private var isLoginMode = true
    private val switchAccountMode get() = arguments?.getBoolean("switch_account") == true
    private val avatarPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        uri?.let { uploadAvatar(it) }
    }
    private var codeRequestPending=false
    private var codeCooldown:kotlinx.coroutines.Job?=null
    private val resendAt=mutableMapOf<String,Long>()
    private fun emailKey()=binding.etEmail.text.toString().trim().lowercase(java.util.Locale.ROOT)
    private fun refreshCodeButton() {
        codeCooldown?.cancel()
        codeCooldown=viewLifecycleOwner.lifecycleScope.launch {
            while(_binding!=null) {
                val seconds=((resendAt[emailKey()] ?: 0L)-System.currentTimeMillis()+999)/1000
                binding.btnSendCode.isEnabled=!codeRequestPending && seconds<=0
                binding.btnSendCode.text=when {
                    codeRequestPending -> UiStrings.s(com.familyrecipes.android.R.string.ui_0881570719)
                    seconds>0 -> UiStrings.f(com.familyrecipes.android.R.string.resend_seconds, seconds)
                    else -> UiStrings.s(com.familyrecipes.android.R.string.ui_d369f43aac)
                }
                if(seconds<=0)break
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    private fun requestRegistrationCode() {
        val email=emailKey()
        if(email.length>100 || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.error=UiStrings.s(com.familyrecipes.android.R.string.ui_b45b4ed55a);return
        }
        codeRequestPending=true;refreshCodeButton()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response=ApiClient.getService().sendRegistrationCode(mapOf("email" to email))
                if(response.isSuccessful && response.body()?.code==200) {
                    resendAt[email]=System.currentTimeMillis()+60000
                    if(email==emailKey()) binding.etVerificationCode.setText("")
                    android.widget.Toast.makeText(context,UiStrings.s(com.familyrecipes.android.R.string.ui_a568feaf47),android.widget.Toast.LENGTH_LONG).show()
                } else {
                    android.widget.Toast.makeText(context,com.familyrecipes.android.data.remote.ApiErrors.message(response,UiStrings.s(com.familyrecipes.android.R.string.ui_152bbcb262)),android.widget.Toast.LENGTH_LONG).show()
                }
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
              catch(_:Exception) { android.widget.Toast.makeText(context,UiStrings.s(com.familyrecipes.android.R.string.ui_c08c2f36d2),android.widget.Toast.LENGTH_LONG).show() }
            finally { codeRequestPending=false;if(_binding!=null)refreshCodeButton() }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        isLoginMode=savedInstanceState?.getBoolean("login_mode",true) ?: true
        // 切换语言会触发 Activity 重建，这里恢复已输入的内容（密码不写入 Bundle）。
        savedInstanceState?.let { state ->
            state.getString("login_email")?.takeIf { it.isNotEmpty() }?.let { binding.etEmail.setText(it) }
            state.getString("login_username")?.takeIf { it.isNotEmpty() }?.let { binding.etUsername.setText(it) }
            state.getString("login_code")?.takeIf { it.isNotEmpty() }?.let { binding.etVerificationCode.setText(it) }
        }
        if (savedInstanceState == null) {
            val argPrefill = arguments?.getString("prefill_email").orEmpty()
            if (argPrefill.isNotBlank()) {
                binding.etEmail.setText(argPrefill)
            } else if (!switchAccountMode && !PreferenceManager.isLoggedIn()) {
                // 未登录时自动填入本机最近一次登录过的邮箱，免去每次重新输入长邮箱
                PreferenceManager.getSavedAccounts().firstOrNull()?.let { recent ->
                    val recentAccount = recent.email.ifBlank { recent.username }
                    if (recentAccount.isNotBlank()) binding.etEmail.setText(recentAccount)
                }
            }
        }
        binding.btnSendCode.setOnClickListener { requestRegistrationCode() }
        binding.tvLoginLanguageZh.setOnClickListener { switchUiLanguage("zh-CN") }
        binding.tvLoginLanguageEn.setOnClickListener { switchUiLanguage("en") }
        binding.etEmail.doAfterTextChanged { binding.etVerificationCode.setText("");refreshCodeButton() }
        checkLoginStatus()
    }

    private fun checkLoginStatus() {
        if (switchAccountMode) {
            // 切换账号页面始终从登录视图开始，登录成功前不改动当前会话。
            showLoginPage()
        } else if (PreferenceManager.isLoggedIn()) {
            // 已登录，显示个人信息页面
            showProfilePage()
        } else {
            // 未登录只切换当前视图，不能重建 Activity，否则生命周期会无限循环。
            showLoginPage()
        }
    }

    private fun showLoginPage() {
        binding.layoutLogin.visibility = View.VISIBLE
        binding.layoutProfile.visibility = View.GONE
        binding.layoutLoginLanguage.visibility = View.VISIBLE

        renderLoginMode()
        styleLoginLanguage()
        setupLoginListeners()
        addSwitchCancelButton()
        addLoginFeedbackEntry()
        renderSavedEmailChipsOnLogin()
        if (!binding.etEmail.text.isNullOrBlank()) {
            binding.etPassword.requestFocus()
        }
    }

    /** 未登录页底部提供轻量问题反馈入口，避免新用户遇到验证码或登录异常时求助无门。 */
    private fun addLoginFeedbackEntry() {
        val container = binding.layoutLogin.getChildAt(0) as? LinearLayout ?: return
        if (container.findViewWithTag<View>("login_feedback_link") != null) return
        val c = requireContext()
        val link = Ui.text(c, c.getString(R.string.login_feedback_entry), 13f, false).apply {
            tag = "login_feedback_link"
            gravity = android.view.Gravity.CENTER
            setTextColor(Ui.muted)
            setPadding(c.dp(8), c.dp(14), c.dp(8), c.dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.FeedbackActivity::class.java))
            }
        }
        container.addView(link, LinearLayout.LayoutParams(-1, -2))
    }

    /** 供切换账号页点击历史账号时直接填入邮箱并聚焦密码框。 */
    fun applyPrefillAccount(accountText: String) {
        if (_binding == null) return
        if (!isLoginMode) {
            isLoginMode = true
            renderLoginMode()
        }
        binding.etEmail.setText(accountText)
        if (accountText.isNotBlank()) {
            binding.etPassword.setText("")
            binding.etPassword.requestFocus()
        } else {
            binding.etEmail.requestFocus()
        }
    }

    /** 未登录页也展示本机登录过的历史邮箱胶囊：点击一键切换填入邮箱（若有未失效会话更可直接秒进）。 */
    private fun renderSavedEmailChipsOnLogin() {
        if (switchAccountMode) return
        val container = binding.layoutLogin.getChildAt(0) as? LinearLayout ?: return
        container.findViewWithTag<View>("saved_email_chips")?.let { container.removeView(it) }
        val saved = PreferenceManager.getSavedAccounts().filter { it.email.isNotBlank() || it.username.isNotBlank() }
        if (saved.isEmpty()) return

        val c = requireContext()
        val strip = HorizontalScrollView(c).apply {
            tag = "saved_email_chips"
            isHorizontalScrollBarEnabled = false
        }
        val row = Ui.row(c).apply { setPadding(0, c.dp(2), 0, c.dp(8)) }
        saved.forEach { acc ->
            val label = acc.email.ifBlank { acc.username }
            val chip = Ui.pillButton(c, "👤 $label") {
                if (!acc.token.isNullOrBlank() && PreferenceManager.switchToSavedAccount(acc)) {
                    quickLinksAdded = false
                    showProfilePage()
                    (activity as? com.familyrecipes.android.ui.MainActivity)?.initializeKitchen()
                    com.familyrecipes.android.util.AuthUtil.completeLogin(requireActivity())
                } else {
                    applyPrefillAccount(label)
                }
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(6) })
        }
        strip.addView(row)
        val tilEmailIndex = (0 until container.childCount).firstOrNull { container.getChildAt(it).id == R.id.til_email } ?: 1
        container.addView(strip, tilEmailIndex, LinearLayout.LayoutParams(-1, -2))
    }

    /** 登录/注册页右上角的中文 / EN 切换，与设置页的“应用语言”共用同一份语言设置。 */
    private fun currentUiLanguage():String {
        val locales=AppCompatDelegate.getApplicationLocales()
        return if(locales.isEmpty) java.util.Locale.getDefault().language else locales[0]?.language ?: "zh"
    }

    private fun styleLoginLanguage() {
        val c=requireContext()
        val english=currentUiLanguage()=="en"
        binding.layoutLoginLanguage.background=android.graphics.drawable.GradientDrawable().apply{
            setColor(Ui.surface);cornerRadius=c.dp(18).toFloat();setStroke(c.dp(1),Ui.outline)
        }
        fun pill(target:TextView,active:Boolean,label:String) {
            target.text=label
            target.setTextColor(if(active) Ui.onBlue else Ui.ink)
            target.background=android.graphics.drawable.GradientDrawable().apply{
                cornerRadius=c.dp(15).toFloat()
                setColor(if(active) Ui.blue else android.graphics.Color.TRANSPARENT)
            }
            target.isClickable=true
            target.isFocusable=true
            target.contentDescription=label
        }
        pill(binding.tvLoginLanguageZh,!english,"中文")
        pill(binding.tvLoginLanguageEn,english,"EN")
    }

    private fun switchUiLanguage(tag:String) {
        val current=currentUiLanguage()
        if((tag=="en")==(current=="en")) return
        // 切换后会跟随配置变化重建界面，输入内容在 onSaveInstanceState 里保留。
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }

    /** 切换账号是独立页面，未完成登录前当前账号保持不变；这里提供返回入口。 */
    private fun addSwitchCancelButton() {
        if (!switchAccountMode || binding.layoutLogin.findViewWithTag<View>("switch_cancel") != null) return
        val c = requireContext()
        val container = binding.layoutLogin.getChildAt(0) as? LinearLayout ?: return
        val cancel = Ui.button(c, UiStrings.s(R.string.cancel_switch)) { requireActivity().finish() }.apply {
            tag = "switch_cancel"
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setTextColor(Ui.muted)
        }
        container.addView(cancel, 0, LinearLayout.LayoutParams(-1, c.dp(44)).apply { bottomMargin = c.dp(4) })
    }

    private var quickLinksAdded=false
    private var stats=mutableMapOf<String,TextView>()
    private fun openRecipes(origin:String="all",known:Boolean=false) {
        startActivity(Intent(requireContext(),RecipeCollectionActivity::class.java).putExtra("origin",origin).putExtra("known",known))
    }
    private fun openMeals(tab:String) {
        val host=activity as? com.familyrecipes.android.ui.MainActivity ?: return
        host.showPage("meals")
        host.switchMealTab(tab)
    }
    private fun showProfilePage() {
        binding.layoutLogin.visibility = View.GONE
        binding.layoutProfile.visibility = View.VISIBLE
        binding.layoutLoginLanguage.visibility = View.GONE
        if (quickLinksAdded) return
        quickLinksAdded = true
        val c = requireContext()
        val root = Ui.box(c, 16).apply { clipChildren = false; clipToPadding = false }
        binding.layoutProfile.removeAllViews()
        binding.layoutProfile.addView(root)

        // 1. 个人信息名片卡（点击名片直接编辑资料，右侧配二维码，去掉原先重复占位的“编辑个人资料”大长条）
        val profileCard = Ui.card(c).apply {
            setPadding(c.dp(16), c.dp(14), c.dp(14), c.dp(14))
        }
        val identity = Ui.row(c).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { showEditProfile() }
        }
        val avatarView = com.familyrecipes.android.ui.design.UserAvatar.current(c, viewLifecycleOwner)
        avatarView.setOnClickListener { avatarPicker.launch("image/*") }
        identity.addView(avatarView, LinearLayout.LayoutParams(c.dp(60), c.dp(60)))

        val bio = Ui.box(c, 0).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(c.dp(14), 0, c.dp(8), 0)
        }
        bio.addView(Ui.text(
            c,
            PreferenceManager.userName ?: UiStrings.s(com.familyrecipes.android.R.string.ui_2878420820),
            20f,
            true
        ).apply { setPadding(0, 0, 0, c.dp(2)) })
        val emailOrHint = PreferenceManager.userEmail?.takeIf { it.isNotBlank() } ?: c.getString(R.string.profile_tap_to_edit)
        bio.addView(Ui.text(c, emailOrHint, 13f).apply {
            setTextColor(Ui.muted)
            setPadding(0, 0, 0, 0)
        })
        identity.addView(bio, LinearLayout.LayoutParams(0, -2, 1f))

        val qr = ImageView(c).apply {
            setImageResource(R.drawable.ic_qr_code)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.ink)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.surfaceAlt)
                cornerRadius = c.dp(12).toFloat()
            }
            setPadding(c.dp(10), c.dp(10), c.dp(10), c.dp(10))
            isFocusable = true
            contentDescription = UiStrings.s(R.string.ui_4a86cd505e)
            setOnClickListener { startActivity(Intent(c, com.familyrecipes.android.ui.social.MyQRCodeActivity::class.java)) }
        }
        identity.addView(qr, LinearLayout.LayoutParams(c.dp(40), c.dp(40)))
        profileCard.addView(identity)

        profileCard.addView(View(c).apply { setBackgroundColor(Ui.outlineSoft) },
            LinearLayout.LayoutParams(-1, 1).apply { topMargin = c.dp(14); bottomMargin = c.dp(10) })

        val numbers = Ui.row(c)
        val statItems = listOf(
            "created" to UiStrings.s(com.familyrecipes.android.R.string.ui_2f8ba39ad4),
            "favorites" to UiStrings.s(com.familyrecipes.android.R.string.ui_975ff67ee1),
            "known" to UiStrings.s(com.familyrecipes.android.R.string.ui_d3617a614a)
        )
        statItems.forEachIndexed { idx, (key, label) ->
            val item = Ui.box(c, 0).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                gravity = android.view.Gravity.CENTER
                minimumHeight = c.dp(48)
                isFocusable = true
            }
            val count = Ui.text(c, "—", 20f, true).apply {
                gravity = android.view.Gravity.CENTER
                setTextColor(Ui.ink)
                setPadding(0, 0, 0, 0)
            }
            stats[key] = count
            item.addView(count)
            item.addView(Ui.text(c, label, 12.5f).apply {
                gravity = android.view.Gravity.CENTER
                setTextColor(Ui.muted)
                setPadding(0, c.dp(2), 0, 0)
            })
            item.setOnClickListener { openRecipes(if (key == "known") "all" else key, key == "known") }
            numbers.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            if (idx < statItems.lastIndex) {
                numbers.addView(View(c).apply { setBackgroundColor(Ui.outlineSoft) },
                    LinearLayout.LayoutParams(1, c.dp(28)))
            }
        }
        profileCard.addView(numbers)
        root.addView(profileCard)

        // 2. 分组一：我的烹饪（与左侧抽屉栏排序、图标、命名完全一致）
        root.addView(Ui.sectionHeader(c, c.getString(R.string.section_my_cooking)))
        val cookingGroup = Ui.groupCard(c).apply {
            addView(Ui.groupRow(c, c.getString(R.string.menu_cooking_records), "", R.drawable.ic_clock_filled) {
                startActivity(Intent(c, com.familyrecipes.android.ui.recipe.CookingRecordsActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_taste_preferences), "", R.drawable.ic_tag_note) {
                startActivity(Intent(c, PreferencesActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_achievements), "", R.drawable.ic_trophy) {
                startActivity(Intent(c, AchievementsActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_browse_history), "", R.drawable.ic_history, showDivider = false) {
                startActivity(Intent(c, com.familyrecipes.android.ui.recipe.RecipeHistoryActivity::class.java))
            })
        }
        root.addView(cookingGroup)

        // 3. 分组二：家庭与空间（与左侧抽屉栏完全一致）
        root.addView(Ui.sectionHeader(c, c.getString(R.string.section_family_space)))
        val curKitchen = PreferenceManager.currentKitchenName?.let { UiStrings.kitchenName(it) }.orEmpty()
        val familyGroup = Ui.groupCard(c).apply {
            addView(Ui.groupRow(c, c.getString(R.string.menu_friends), "", R.drawable.ic_friends) {
                startActivity(Intent(c, com.familyrecipes.android.ui.social.FriendsListActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_groups), "", R.drawable.ic_groups) {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.ManagementActivity::class.java).putExtra("groups", true))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_kitchens), curKitchen, R.drawable.ic_ui_kitchen, showDivider = false) {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.ManagementActivity::class.java))
            })
        }
        root.addView(familyGroup)

        // 4. 分组三：工具与系统（与左侧抽屉栏完全一致）
        root.addView(Ui.sectionHeader(c, c.getString(R.string.section_tools_system)))
        val systemGroup = Ui.groupCard(c).apply {
            addView(Ui.groupRow(c, c.getString(R.string.menu_batch_import), "JSON", R.drawable.ic_import_json) {
                startActivity(Intent(c, com.familyrecipes.android.ui.importer.ImportActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_ai_usage), "", R.drawable.ic_recommend) {
                startActivity(Intent(c, AiUsageActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_recently_deleted), "", R.drawable.ic_ui_draft) {
                startActivity(Intent(c, RecentlyDeletedActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_guide), "", R.drawable.ic_recipe_open_book) {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.LearningActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_bug_report), "", R.drawable.ic_message) {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.FeedbackActivity::class.java))
            })
            addView(Ui.groupRow(c, c.getString(R.string.menu_settings), "", R.drawable.ic_settings, showDivider = false) {
                startActivity(Intent(c, com.familyrecipes.android.ui.settings.SettingsActivity::class.java))
            })
        }
        root.addView(systemGroup)

        loadRecipeCounts()
    }

    private fun setupLoginListeners() {
        binding.tvForgotPassword.setOnClickListener {
            // 忘记密码只支持邮箱，用户名登录时不预填。
            val value = binding.etEmail.text.toString().trim()
            startActivity(Intent(requireContext(),ForgotPasswordActivity::class.java)
                .putExtra("email", if (value.contains("@")) value else ""))
        }

        // 登录按钮
        binding.btnLogin.setOnClickListener {
            if (isLoginMode) {
                performLogin()
            } else {
                performRegister()
            }
        }

        // 切换登录/注册
        binding.tvSwitchMode.setOnClickListener {
            switchMode()
        }
    }
    
    /**
     * 切换登录/注册模式
     */
    private fun switchMode() {
        isLoginMode = !isLoginMode
        renderLoginMode()
    }
    private fun renderLoginMode() {
        binding.layoutVerification.visibility=if(isLoginMode) View.GONE else View.VISIBLE
        refreshCodeButton()
        if (isLoginMode) {
            binding.layoutUsername.visibility = View.GONE
            binding.etEmail.hint = getString(R.string.login_account_hint)
            binding.tilEmail.hint = getString(R.string.login_account_hint)
            binding.etEmail.inputType = android.text.InputType.TYPE_CLASS_TEXT
            binding.btnLogin.text = UiStrings.s(com.familyrecipes.android.R.string.ui_402d19e50f)
            binding.tvSwitchMode.text = UiStrings.s(com.familyrecipes.android.R.string.ui_d8f9fa703c)
        } else {
            binding.layoutUsername.visibility = View.VISIBLE
            binding.etEmail.hint = UiStrings.s(com.familyrecipes.android.R.string.ui_3bc5e602b2)
            binding.tilEmail.hint = UiStrings.s(com.familyrecipes.android.R.string.ui_3bc5e602b2)
            binding.etEmail.inputType = android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            binding.btnLogin.text = UiStrings.s(com.familyrecipes.android.R.string.ui_fe0e8bf768)
            binding.tvSwitchMode.text = UiStrings.s(com.familyrecipes.android.R.string.ui_7c1277e4fd)
        }
    }

    override fun onSaveInstanceState(outState:Bundle) {
        outState.putBoolean("login_mode",isLoginMode)
        _binding?.let { b ->
            outState.putString("login_email",b.etEmail.text?.toString().orEmpty())
            outState.putString("login_username",b.etUsername.text?.toString().orEmpty())
            outState.putString("login_code",b.etVerificationCode.text?.toString().orEmpty())
        }
        super.onSaveInstanceState(outState)
    }

    private fun performLogin() {
        val account = binding.etEmail.text.toString().trim()
        val password = binding.etPassword.text.toString()

        if (account.isEmpty() || password.isEmpty()) {
            android.widget.Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_fe142a5429), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnLogin.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val request = mapOf("account" to account, "password" to password)
                val response = ApiClient.getService().login(request)

                if (response.isSuccessful && response.body()?.code == 200) {
                    val loginData = response.body()?.data
                    if (loginData != null) {
                        PreferenceManager.saveLoginInfo(
                            loginData.token,
                            loginData.user.id,
                            loginData.user.email,
                            loginData.user.username
                        )
                        if (switchAccountMode) {
                            // 新账号登录成功，关闭切换页，回到原来的页面。
                            requireActivity().setResult(android.app.Activity.RESULT_OK)
                            requireActivity().finish()
                            return@launch
                        }
                        quickLinksAdded = false
                        showProfilePage()
                        (activity as? com.familyrecipes.android.ui.MainActivity)?.initializeKitchen()
                        com.familyrecipes.android.util.AuthUtil.completeLogin(requireActivity())
                    }
                } else {
                    android.widget.Toast.makeText(context, com.familyrecipes.android.data.remote.ApiErrors.message(response, UiStrings.s(com.familyrecipes.android.R.string.ui_b6076a055f)), android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                context?.let { android.widget.Toast.makeText(it, Ui.errorMessage(it, e), android.widget.Toast.LENGTH_SHORT).show() }
            } finally {
                _binding?.btnLogin?.isEnabled = true
            }
        }
    }

    private fun performRegister() {
        val email = binding.etEmail.text.toString().trim()
        val password = binding.etPassword.text.toString()
        val username = binding.etUsername.text.toString().trim().ifEmpty {
            // 生成随机用户名：家肴用户_<5位随机字符>
            getString(R.string.review_default_username,generateRandomString(5))
        }

        binding.etEmail.error = null
        binding.etPassword.error = null
        binding.etUsername.error = null
        if (email.length > 100 || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.error = UiStrings.s(com.familyrecipes.android.R.string.ui_b45b4ed55a)
            binding.etEmail.requestFocus()
            return
        }
        com.familyrecipes.android.util.PasswordRules.registrationError(requireContext(), password)?.let { error ->
            binding.etPassword.error = error
            binding.etPassword.requestFocus()
            return
        }
        if (username.length > 50) {
            binding.etUsername.error = UiStrings.s(com.familyrecipes.android.R.string.ui_8a56d0cff6)
            binding.etUsername.requestFocus()
            return
        }

        val code=binding.etVerificationCode.text.toString().trim()
        if(!code.matches(Regex("[0-9]{6}"))) {
            binding.etVerificationCode.error=UiStrings.s(com.familyrecipes.android.R.string.ui_8ac9af261b)
            binding.etVerificationCode.requestFocus()
            return
        }
        binding.btnLogin.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val request = mapOf("email" to email, "password" to password, "username" to username, "code" to code)
                val response = ApiClient.getService().register(request)

                if (response.isSuccessful && response.body()?.code == 200) {
                    android.widget.Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_784c4de2e4), android.widget.Toast.LENGTH_SHORT).show()
                    // 先切回登录态视图再自动登录，即使网络偶发抖动也不会卡在已消耗验证码的注册表单上
                    isLoginMode = true
                    renderLoginMode()
                    performLogin()
                } else {
                    android.widget.Toast.makeText(context, com.familyrecipes.android.data.remote.ApiErrors.message(response, UiStrings.s(com.familyrecipes.android.R.string.ui_1c56d8c5aa)), android.widget.Toast.LENGTH_SHORT).show()
                    binding.btnLogin.isEnabled = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, Ui.errorMessage(requireContext(),e), android.widget.Toast.LENGTH_SHORT).show()
                binding.btnLogin.isEnabled = true
            }
        }
    }

    private fun showEditProfile() {
        val c = requireContext()
        val input = EditText(c).apply {
            setText(PreferenceManager.userName.orEmpty())
            setSelection(text.length)
            hint = UiStrings.s(R.string.username)
            filters = arrayOf(android.text.InputFilter.LengthFilter(50))
            setSingleLine(true)
        }
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(20), c.dp(8), c.dp(20), 0)
            addView(Ui.button(c, UiStrings.s(R.string.change_avatar)) { avatarPicker.launch("image/*") },
                LinearLayout.LayoutParams(-1, c.dp(44)).apply { topMargin = c.dp(8); bottomMargin = c.dp(14) })
            addView(Ui.text(c, UiStrings.s(R.string.username), 14f, false).apply { setTextColor(Ui.muted) })
            addView(input, LinearLayout.LayoutParams(-1, c.dp(52)))
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(c)
            .setTitle(UiStrings.s(R.string.edit_profile))
            .setView(box)
            .setPositiveButton(UiStrings.s(R.string.save), null)
            .setNegativeButton(UiStrings.s(R.string.cancel), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    input.error = UiStrings.s(R.string.username)
                    return@setOnClickListener
                }
                dialog.dismiss()
                saveUsername(name)
            }
        }
        dialog.show()
    }

    private fun saveUsername(name: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.getService().updateProfile(mapOf("username" to name))
                if (response.isSuccessful && response.body()?.code == 200) {
                    PreferenceManager.userName = name
                    quickLinksAdded = false
                    showProfilePage()
                    (activity as? com.familyrecipes.android.ui.MainActivity)?.refreshAvatar()
                    android.widget.Toast.makeText(context, UiStrings.s(R.string.profile_updated), android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(context, com.familyrecipes.android.data.remote.ApiErrors.message(response, UiStrings.s(R.string.profile_updated)), android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, Ui.errorMessage(requireContext(), e), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun uploadAvatar(uri: android.net.Uri) {
        val c = requireContext()
        val file = java.io.File(c.cacheDir, "avatar-${System.currentTimeMillis()}.jpg")
        try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: return
        } catch (e: Exception) {
            android.widget.Toast.makeText(c, Ui.errorMessage(c, e), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        android.widget.Toast.makeText(c, UiStrings.s(R.string.avatar_uploading), android.widget.Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val part = okhttp3.MultipartBody.Part.createFormData(
                    "file", file.name, file.asRequestBody("image/*".toMediaType())
                )
                val uploaded = ApiClient.getService().uploadImage(part, "avatar")
                val url = if (uploaded.isSuccessful && uploaded.body()?.code == 200) uploaded.body()?.data else null
                if (url.isNullOrBlank()) {
                    android.widget.Toast.makeText(context, UiStrings.s(R.string.upload_failed), android.widget.Toast.LENGTH_LONG).show()
                    return@launch
                }
                val body = mutableMapOf("username" to (PreferenceManager.userName.orEmpty()), "avatar" to url)
                val response = ApiClient.getService().updateProfile(body)
                if (response.isSuccessful && response.body()?.code == 200) {
                    (activity as? com.familyrecipes.android.ui.MainActivity)?.refreshAvatar()
                    quickLinksAdded = false
                    showProfilePage()
                    android.widget.Toast.makeText(context, UiStrings.s(R.string.avatar_updated), android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(context, com.familyrecipes.android.data.remote.ApiErrors.message(response, UiStrings.s(R.string.avatar_updated)), android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, Ui.errorMessage(requireContext(), e), android.widget.Toast.LENGTH_LONG).show()
            } finally {
                file.delete()
            }
        }
    }

    private fun loadRecipeCounts() {
        stats.forEach { (key, view) ->
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val page = Ui.data(
                        ApiClient.getService().browseRecipes(
                            kitchenId = null,
                            scope = "mine",
                            origin = if (key == "known") "all" else key,
                            known = key == "known"
                        )
                    )
                    view.setOnClickListener(null)
                    view.isClickable = false
                    view.text = page.total.toString()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    view.text = UiStrings.s(com.familyrecipes.android.R.string.ui_132c5cdcce)
                    view.setOnClickListener { loadRecipeCounts() }
                }
            }
        }
    }

    private fun generateRandomString(length: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return (1..length)
            .map { chars.random() }
            .joinToString("")
    }

    override fun onResume() {
        super.onResume()
        val hadProfile=quickLinksAdded
        checkLoginStatus()
        if(hadProfile && PreferenceManager.isLoggedIn())loadRecipeCounts()
    }

    override fun onHiddenChanged(hidden:Boolean) {
        super.onHiddenChanged(hidden)
        if(!hidden && _binding!=null){quickLinksAdded=false;stats.clear();checkLoginStatus()}
    }

    override fun onDestroyView() {
        super.onDestroyView()
        quickLinksAdded=false
        stats.clear()
        _binding = null
    }

    private fun showTrash() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response=ApiClient.getService().getMediaTrash()
                check(response.isSuccessful && response.body()?.code==200)
                val files=response.body()?.data.orEmpty()
                Ui.chooseSheet(requireContext(),UiStrings.s(com.familyrecipes.android.R.string.ui_3aa47b363c),
                    files.map { "${it.category} · ${it.filename}${if(it.purgedAt!=null) getString(R.string.review_purged) else ""}" }) { picked ->
                        val file=files.getOrNull(picked.firstOrNull()?:return@chooseSheet) ?: return@chooseSheet
                        if(file.purgedAt==null) androidx.appcompat.app.AlertDialog.Builder(requireContext()).setMessage(UiStrings.s(com.familyrecipes.android.R.string.ui_34053f01aa))
                            .setPositiveButton(UiStrings.s(com.familyrecipes.android.R.string.ui_c7db6d4f1a)) { _,_ -> viewLifecycleOwner.lifecycleScope.launch {
                                try { val result=ApiClient.getService().restoreMedia(file.filename)
                                    check(result.isSuccessful && result.body()?.code==200);showTrash()
                                } catch(e:kotlinx.coroutines.CancellationException) { throw e }
                                  catch(_:Exception) { android.widget.Toast.makeText(context,UiStrings.s(com.familyrecipes.android.R.string.ui_2e827d23cb),android.widget.Toast.LENGTH_SHORT).show() }
                            } }.setNegativeButton(UiStrings.s(com.familyrecipes.android.R.string.ui_625fb26b4b),null).show()
                    }
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
              catch(_:Exception) { android.widget.Toast.makeText(context,UiStrings.s(com.familyrecipes.android.R.string.ui_227cc473cf),android.widget.Toast.LENGTH_SHORT).show() }
        }
    }
}
