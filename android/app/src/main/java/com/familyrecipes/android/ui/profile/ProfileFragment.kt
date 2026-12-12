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
        binding.layoutLogin.visibility=View.GONE
        binding.layoutProfile.visibility=View.VISIBLE
        binding.layoutLoginLanguage.visibility=View.GONE
        if(quickLinksAdded)return
        quickLinksAdded=true
        val c=requireContext()
        val root=Ui.box(c).apply{clipChildren=false;clipToPadding=false}
        binding.layoutProfile.removeAllViews();binding.layoutProfile.addView(root)
        val identity=Ui.row(c)
        val avatarView = com.familyrecipes.android.ui.design.UserAvatar.current(c, viewLifecycleOwner)
        avatarView.setOnClickListener { avatarPicker.launch("image/*") }
        identity.addView(avatarView,LinearLayout.LayoutParams(c.dp(76),c.dp(76)))
        val bio=Ui.box(c,0).apply{setPadding(c.dp(16),0,0,0)}
        bio.addView(Ui.text(c,PreferenceManager.userName ?: UiStrings.s(com.familyrecipes.android.R.string.ui_2878420820),25f,true))
        bio.addView(Ui.text(c,PreferenceManager.userEmail.orEmpty(),14f).apply{setTextColor(Ui.muted)})
        identity.addView(bio,LinearLayout.LayoutParams(0,-2,1f));root.addView(identity)
        val editRow=Ui.row(c).apply{gravity=android.view.Gravity.CENTER_VERTICAL; setPadding(0,0,0,0);clipChildren=false;clipToPadding=false;minimumHeight=c.dp(76)}
        val edit=Ui.entry(c, UiStrings.s(R.string.edit_profile), UiStrings.s(R.string.edit_profile_sub), R.drawable.ic_person_filled) { showEditProfile() }.apply{
            layoutParams=LinearLayout.LayoutParams(0,c.dp(60),1f)
        }
        editRow.addView(edit)
        val qr=ImageView(c).apply{
            setImageResource(R.drawable.ic_qr_code); imageTintList=android.content.res.ColorStateList.valueOf(Ui.ink)
            background=android.graphics.drawable.GradientDrawable().apply{setColor(Ui.surface);cornerRadius=c.dp(18).toFloat();setStroke(c.dp(1),Ui.outline)}
            setPadding(c.dp(15),c.dp(15),c.dp(15),c.dp(15)); isFocusable=true
            contentDescription=UiStrings.s(R.string.ui_4a86cd505e)
            setOnClickListener{startActivity(Intent(c,com.familyrecipes.android.ui.social.MyQRCodeActivity::class.java))}
        }
        editRow.addView(qr, LinearLayout.LayoutParams(c.dp(60),c.dp(60)).apply{marginStart=c.dp(8)})
        root.addView(editRow)
        val numbers=Ui.card(c).apply{orientation=LinearLayout.HORIZONTAL;setPadding(0,c.dp(9),0,c.dp(9))}
        listOf("created" to UiStrings.s(com.familyrecipes.android.R.string.ui_2f8ba39ad4),"favorites" to UiStrings.s(com.familyrecipes.android.R.string.ui_975ff67ee1),"known" to UiStrings.s(com.familyrecipes.android.R.string.ui_d3617a614a)).forEach{(key,label)->
            val item=Ui.box(c,0).apply{setBackgroundColor(android.graphics.Color.TRANSPARENT);gravity=android.view.Gravity.CENTER;minimumHeight=c.dp(54);isFocusable=true}
            val count=Ui.text(c,"—",23f,true).apply{gravity=android.view.Gravity.CENTER;setTextColor(Ui.blue);setPadding(0,0,0,0)}
            stats[key]=count;item.addView(count);item.addView(Ui.text(c,label,13f).apply{gravity=android.view.Gravity.CENTER;setPadding(0,c.dp(2),0,0)})
            item.setOnClickListener{openRecipes(if(key=="known")"all" else key,key=="known")}
            numbers.addView(item,LinearLayout.LayoutParams(0,-2,1f))
        }
        root.addView(numbers,LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(12);bottomMargin=c.dp(8)})
        root.addView(Ui.text(c,c.getString(R.string.profile_section_traits),21f,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(10)})
        root.addView(Ui.entry(c,c.getString(com.familyrecipes.android.R.string.cooking_records_title),c.getString(com.familyrecipes.android.R.string.cooking_records_subtitle),R.drawable.ic_clock_filled){startActivity(Intent(c,com.familyrecipes.android.ui.recipe.CookingRecordsActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.entry(c,UiStrings.s(com.familyrecipes.android.R.string.preferences_title),UiStrings.s(com.familyrecipes.android.R.string.preferences_subtitle),R.drawable.ic_tag_note){startActivity(Intent(c,PreferencesActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.entry(c,c.getString(com.familyrecipes.android.R.string.achievements_title),c.getString(com.familyrecipes.android.R.string.achievements_subtitle),R.drawable.ic_trophy){startActivity(Intent(c,com.familyrecipes.android.ui.profile.AchievementsActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.text(c,UiStrings.s(com.familyrecipes.android.R.string.ui_eddeaaf2ee),21f,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(14)})
        val kitchens=Ui.box(c,0);root.addView(kitchens)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val all=Ui.data(ApiClient.getService().getKitchens())
                // 个人空间（私人厨房）只展示一个厨房，多余的历史厨房放到「厨房管理」里处理，避免同名重复
                val personalGroups=runCatching{Ui.data(ApiClient.getService().getGroupsList()).filter{it.personal}.map{it.id}.toSet()}.getOrDefault(emptySet())
                val rows=all.groupBy{it.groupId}.flatMap{(gid,ks)->
                    if(gid in personalGroups) listOf(ks.firstOrNull{it.id==PreferenceManager.currentKitchenId} ?: ks.first()) else ks
                }
                rows.forEach{k->kitchens.addView(Ui.entry(c,UiStrings.kitchenName(k.name),if(k.id==PreferenceManager.currentKitchenId)UiStrings.s(com.familyrecipes.android.R.string.ui_d2d6ba5b26) else UiStrings.s(com.familyrecipes.android.R.string.ui_c018eeb2d2),R.drawable.ic_ui_kitchen){PreferenceManager.saveCurrentKitchen(k.id,k.name);PreferenceManager.currentGroupId=k.groupId;(activity as? com.familyrecipes.android.ui.MainActivity)?.showPage("stock");requireActivity().recreate()})}
                if(rows.isEmpty())kitchens.addView(Ui.text(c,UiStrings.s(com.familyrecipes.android.R.string.ui_e22e0575cb)))
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){kitchens.addView(Ui.button(c,UiStrings.s(com.familyrecipes.android.R.string.ui_867f270c2e)){quickLinksAdded=false;showProfilePage()})}
        }
        root.addView(Ui.text(c,UiStrings.s(com.familyrecipes.android.R.string.ui_4fa105b9e2),20f,true),LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(14)})
        root.addView(Ui.entry(c,UiStrings.s(com.familyrecipes.android.R.string.ui_5ac95e3cdd),"",R.drawable.ic_history){startActivity(Intent(c,com.familyrecipes.android.ui.recipe.RecipeHistoryActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.entry(c,UiStrings.s(R.string.profile_import_entry),UiStrings.s(R.string.profile_import_subtitle),R.drawable.ic_book_outline){startActivity(Intent(c,com.familyrecipes.android.ui.importer.ImportActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.entry(c,UiStrings.s(com.familyrecipes.android.R.string.ui_c3af9f8f1d),UiStrings.s(com.familyrecipes.android.R.string.ui_a1d036fe76),R.drawable.ic_ui_draft){startActivity(Intent(c,com.familyrecipes.android.ui.profile.RecentlyDeletedActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
        root.addView(Ui.entry(c,UiStrings.s(com.familyrecipes.android.R.string.ui_e366ccf155),UiStrings.s(com.familyrecipes.android.R.string.ui_c86435dc69),R.drawable.ic_settings){startActivity(Intent(c,com.familyrecipes.android.ui.settings.SettingsActivity::class.java))},
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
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
                android.widget.Toast.makeText(context, UiStrings.s(com.familyrecipes.android.R.string.ui_0bffc62bb3), android.widget.Toast.LENGTH_SHORT).show()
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
                    
                    // 注册成功后自动登录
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
        stats.forEach{(key,view)->viewLifecycleOwner.lifecycleScope.launch {
            try {
                val page=Ui.data(ApiClient.getService().browseRecipes(PreferenceManager.currentKitchenId,scope="mine",origin=if(key=="known")"all" else key,known=key=="known"))
                view.text=page.total.toString()
            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){view.text=UiStrings.s(com.familyrecipes.android.R.string.ui_132c5cdcce);view.setOnClickListener{loadRecipeCounts()}}
        }}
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
