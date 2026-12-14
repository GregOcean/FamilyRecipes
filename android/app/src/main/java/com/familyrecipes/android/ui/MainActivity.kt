package com.familyrecipes.android.ui

import com.familyrecipes.android.ui.design.UiStrings
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.Kitchen
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.fridge.*
import com.familyrecipes.android.ui.meal.*
import com.familyrecipes.android.ui.message.MessageFragment
import com.familyrecipes.android.ui.profile.ProfileFragment
import com.familyrecipes.android.ui.recipe.*
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.familyrecipes.android.data.local.FriendInvitations
import com.familyrecipes.android.data.local.LocalStore

class MainActivity : AppCompatActivity() {
    private lateinit var drawer: DrawerLayout
    private lateinit var recipeSearch: TextView
    private lateinit var inventorySearch: EditText
    private lateinit var messageSearch: EditText
    private lateinit var stockScanBtn: androidx.appcompat.widget.AppCompatImageButton
    private lateinit var messageScanBtn: androidx.appcompat.widget.AppCompatImageButton
    private lateinit var headerSpacer: android.view.View
    private lateinit var mealOrderTab: com.google.android.material.button.MaterialButton
    private lateinit var mealPrepTab: com.google.android.material.button.MaterialButton
    private lateinit var kitchenLabel: Button
    private lateinit var container: FrameLayout
    private lateinit var bottom: LinearLayout
    private lateinit var avatar: FrameLayout
    private var identityId = PreferenceManager.userId
    private val screenAccount = PreferenceManager.userId
    private var invitationCount = 0
    private var pendingPage: String? = null
    private var pendingLaunch: Intent? = null
    private var pendingNeedsKitchen = false
    private var pendingSources: String? = null
    private var pendingStorageFilter: String? = null
    private val notificationPermission =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { _ ->
            (supportFragmentManager.findFragmentByTag("main:messages") as? MessageFragment)?.refreshNotificationState()
        }
    private var kitchenJob: Job? = null
    private var selected = "recipes"
    private var lastBackAt = 0L
    private var mealTab = "fridge"
    private lateinit var mealModeSwitch: LinearLayout
    private lateinit var mealFridgeSeg: TextView
    private lateinit var mealListSeg: TextView
    private var currentKitchenName = UiStrings.s(com.familyrecipes.android.R.string.ui_056b3fdd26)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.post { com.familyrecipes.android.ui.update.UpdateChecker.maybePrompt(this) }
        pendingPage = state?.getString("pending_page")
        pendingLaunch = state?.getParcelable("pending_launch")
        pendingNeedsKitchen = state?.getBoolean("pending_kitchen") ?: false
        pendingSources = state?.getString("pending_sources")
        mealTab = if (state?.getString("meal_tab") == "list") "list" else "fridge"
        drawer = DrawerLayout(this)
        val shell = Ui.box(this, 0)
        val top =
            Ui.row(this).apply {
                setPadding(12.dp(), 7.dp(), 12.dp(), 5.dp())
                setBackgroundColor(Ui.bg)
                elevation = 0f
            }
        val menuButton =
            androidx.appcompat.widget.AppCompatImageButton(this).apply {
                setImageResource(R.drawable.ic_menu_paper)
                background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_paper_pill)
                setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
                contentDescription = UiStrings.s(com.familyrecipes.android.R.string.ui_a9e2bd537b)
                setOnClickListener { drawer.openDrawer(GravityCompat.START) }
            }
        top.addView(
            menuButton,
            LinearLayout.LayoutParams(42.dp(), 42.dp()).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = 2.dp()
            })
        kitchenLabel =
            Ui.button(this, PreferenceManager.currentKitchenName ?: UiStrings.s(com.familyrecipes.android.R.string.ui_056b3fdd26)) {
                    showSwitchKitchenDialog()
                }
                .apply {
                    backgroundTintList =
                        android.content.res.ColorStateList.valueOf(
                            android.graphics.Color.TRANSPARENT)
                }
        kitchenLabel.apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            textSize = 13f
            typeface = android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.BOLD)
            setTextColor(Ui.primaryDark)
            minHeight = 0
            minimumHeight = 0
            setPadding(4.dp(), 0, 4.dp(), 0)
            background = null
            stateListAnimator = null
            elevation = 0f
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        top.addView(kitchenLabel, LinearLayout.LayoutParams(126.dp(), -2))
        recipeSearch=TextView(this).apply {
            text=getString(R.string.recipe_search_short)
            maxLines=1
            ellipsize=android.text.TextUtils.TruncateAt.END
            textSize=14f
            typeface=android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.muted)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_search)
                    ?.mutate()?.apply {
                        setTint(Ui.ink)
                        setBounds(0, 0, 18.dp(), 18.dp())
                    },
                null, null, null)
            compoundDrawablePadding=7.dp()
            background=android.graphics.drawable.GradientDrawable().apply {
                shape=android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius=20.dp().toFloat()
                setColor(Ui.surface)
                setStroke(1.dp(), Ui.outline)
            }
            setPadding(12.dp(),0,12.dp(),0)
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            isClickable=true
            isFocusable=true
            setOnClickListener{openRecipeSearch()}
        }
        top.addView(recipeSearch,LinearLayout.LayoutParams(0,40.dp(),1f).apply{marginEnd=4.dp()})
        inventorySearch = EditText(this).apply {
            hint = getString(R.string.ui_93e4998872)
            textSize = 14f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.ink)
            setHintTextColor(Ui.muted)
            background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.search_background)
            setPadding(14.dp(), 8.dp(), 14.dp(), 8.dp())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            visibility = android.view.View.GONE
            val icon = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_search)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = 8.dp()
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
                this, android.content.res.ColorStateList.valueOf(Ui.ink))
        }
        inventorySearch.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else false
        }
        top.addView(inventorySearch, LinearLayout.LayoutParams(0, 40.dp(), 1f).apply { marginEnd = 4.dp() })
        inventorySearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val query = s?.toString()?.trim() ?: ""
                val fridge = supportFragmentManager.findFragmentByTag("main:stock") as? FridgeFragment
                fridge?.filterByQuery(query)
            }
        })
        messageSearch = EditText(this).apply {
            hint = getString(R.string.chat_search_hint)
            textSize = 14f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setTextColor(Ui.ink)
            setHintTextColor(Ui.muted)
            background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.search_background)
            setPadding(14.dp(), 8.dp(), 14.dp(), 8.dp())
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(android.text.InputFilter.LengthFilter(100))
            visibility = android.view.View.GONE
            val icon = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_search)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = 8.dp()
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
                this, android.content.res.ColorStateList.valueOf(Ui.ink))
        }
        messageSearch.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else false
        }
        messageSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val fragment = supportFragmentManager.findFragmentByTag("main:messages") as? MessageFragment
                fragment?.setSearchQuery(s?.toString().orEmpty())
            }
        })
        top.addView(messageSearch, LinearLayout.LayoutParams(0, 40.dp(), 1f).apply { marginEnd = 4.dp() })
        stockScanBtn = androidx.appcompat.widget.AppCompatImageButton(this).apply {
            setImageResource(R.drawable.ic_scan_square)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.iconColor(R.drawable.ic_scan_square))
            background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_paper_pill)
            setPadding(9.dp(), 9.dp(), 9.dp(), 9.dp())
            contentDescription = getString(R.string.scan_receipt_quick)
            visibility = android.view.View.GONE
            setOnClickListener {
                openAuthorized(Intent(this@MainActivity, ReceiptActivity::class.java).putExtra("mode", "receipt"), true)
            }
        }
        top.addView(stockScanBtn, LinearLayout.LayoutParams(40.dp(), 40.dp()).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = 4.dp()
        })
        messageScanBtn = androidx.appcompat.widget.AppCompatImageButton(this).apply {
            setImageResource(R.drawable.ic_scan_qr)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.iconColor(R.drawable.ic_scan_qr))
            background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_paper_pill)
            setPadding(9.dp(), 9.dp(), 9.dp(), 9.dp())
            contentDescription = getString(R.string.scan_friend_quick)
            visibility = android.view.View.GONE
            setOnClickListener {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.social.ScanQRActivity::class.java))
            }
        }
        top.addView(messageScanBtn, LinearLayout.LayoutParams(40.dp(), 40.dp()).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = 4.dp()
        })
        headerSpacer = android.view.View(this)
        top.addView(headerSpacer, LinearLayout.LayoutParams(0, 1, 1f))
        mealOrderTab = Ui.button(this, UiStrings.s(com.familyrecipes.android.R.string.ui_d85522beda)) { switchMealTab("fridge") }.apply {
            visibility=android.view.View.GONE
        }
        mealPrepTab = Ui.button(this, UiStrings.s(com.familyrecipes.android.R.string.ui_90e2746c75)) { switchMealTab("list") }.apply {
            visibility=android.view.View.GONE
        }
        // 「安排」顶栏右侧双段式视图切换：[ 🧊 冰箱门 | 📋 备菜单 ]
        mealModeSwitch = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(2.dp(), 2.dp(), 2.dp(), 2.dp())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.surface)
                cornerRadius = 18.dp().toFloat()
                setStroke(1.dp(), Ui.outline)
            }
            visibility = android.view.View.GONE
        }
        mealFridgeSeg = TextView(this).apply {
            text = getString(R.string.meal_tab_fridge_door)
            textSize = 12f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setPadding(10.dp(), 0, 10.dp(), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { switchMealTab("fridge") }
        }
        mealListSeg = TextView(this).apply {
            text = getString(R.string.meal_tab_prep_list)
            textSize = 12f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setPadding(10.dp(), 0, 10.dp(), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { switchMealTab("list") }
        }
        mealModeSwitch.addView(mealFridgeSeg, LinearLayout.LayoutParams(-2, -1))
        mealModeSwitch.addView(mealListSeg, LinearLayout.LayoutParams(-2, -1))
        top.addView(mealModeSwitch, LinearLayout.LayoutParams(-2, 36.dp()).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = 2.dp()
        })
        avatar=FrameLayout(this).apply {
            contentDescription=getString(R.string.ui_c32eedbf88)
            isFocusable=true
            setBackgroundResource(R.drawable.bg_paper_avatar)
            setOnClickListener {showPage("profile")}
        }
        refreshAvatar()
        top.addView(avatar,LinearLayout.LayoutParams(40.dp(),40.dp()).apply {gravity=Gravity.CENTER_VERTICAL;marginStart=4.dp();marginEnd=6.dp()})
        shell.addView(top, LinearLayout.LayoutParams(-1, -2))
        container = FrameLayout(this).apply { id = R.id.fragment_container }
        shell.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        bottom = Ui.row(this).apply {
            setPadding(4.dp(), 2.dp(), 4.dp(), 2.dp())
            background = androidx.core.content.ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_paper_nav)
            elevation = 0f
        }
        shell.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(10.dp(), 2.dp(), 10.dp(), 4.dp())
        })
        drawer.addView(shell, DrawerLayout.LayoutParams(-1, -1))
        val panel = Ui.box(this, 14)
        panel.addView(Ui.text(this, getString(R.string.app_name), 19f, true).apply {
            setPadding(4.dp(), 6.dp(), 4.dp(), 2.dp())
        })
        fun addDrawerRow(card: LinearLayout, titleRes: Int, icon: Int, showDivider: Boolean = true, action: () -> Unit) {
            card.addView(Ui.groupRow(this, getString(titleRes), "", icon, showDivider = showDivider) {
                drawer.closeDrawers()
                action()
            })
        }

        // 与「我的」页面严格保持同一套三段式分组、排序与命名
        panel.addView(Ui.sectionHeader(this, getString(R.string.section_my_cooking)))
        panel.addView(Ui.groupCard(this).apply {
            addDrawerRow(this, R.string.menu_my_recipes, R.drawable.ic_book_outline) {
                pendingSources = "created"
                if (!PreferenceManager.isLoggedIn()) {
                    pendingPage = "recipes"
                    showPage("profile")
                } else showPage("recipes")
            }
            addDrawerRow(this, R.string.menu_cooking_records, R.drawable.ic_clock_filled) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.recipe.CookingRecordsActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_taste_preferences, R.drawable.ic_tag_note) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.profile.PreferencesActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_achievements, R.drawable.ic_trophy) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.profile.AchievementsActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_browse_history, R.drawable.ic_history, showDivider = false) {
                startActivity(Intent(this@MainActivity, com.familyrecipes.android.ui.recipe.RecipeHistoryActivity::class.java))
            }
        })

        panel.addView(Ui.sectionHeader(this, getString(R.string.section_family_space)))
        panel.addView(Ui.groupCard(this).apply {
            addDrawerRow(this, R.string.menu_friends, R.drawable.ic_friends) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.social.FriendsListActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_groups, R.drawable.ic_groups) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.settings.ManagementActivity::class.java).putExtra("groups", true))
            }
            addDrawerRow(this, R.string.menu_kitchens, R.drawable.ic_ui_kitchen, showDivider = false) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.settings.ManagementActivity::class.java))
            }
        })

        panel.addView(Ui.sectionHeader(this, getString(R.string.section_tools_system)))
        panel.addView(Ui.groupCard(this).apply {
            addDrawerRow(this, R.string.menu_batch_import, R.drawable.ic_import_json) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.importer.ImportActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_ai_usage, R.drawable.ic_recommend) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.profile.AiUsageActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_recently_deleted, R.drawable.ic_ui_draft) {
                openAuthorized(Intent(this@MainActivity, com.familyrecipes.android.ui.profile.RecentlyDeletedActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_guide, R.drawable.ic_recipe_open_book) {
                startActivity(Intent(this@MainActivity, com.familyrecipes.android.ui.settings.LearningActivity::class.java))
            }
            addDrawerRow(this, R.string.menu_bug_report, R.drawable.ic_message, showDivider = false) {
                startActivity(Intent(this@MainActivity, com.familyrecipes.android.ui.settings.FeedbackActivity::class.java))
            }
        })
        fun bottomAction(label: String, icon: Int, action: () -> Unit): LinearLayout {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(8.dp(), 10.dp(), 8.dp(), 10.dp())
                minimumHeight = 68.dp()
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Ui.surface)
                    cornerRadius = 18.dp().toFloat()
                    setStroke(1.dp(), Ui.outline)
                }
                isFocusable = true
                contentDescription = label
                setOnClickListener {
                    drawer.closeDrawers()
                    action()
                }
            }
            card.addView(ImageView(this).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(Ui.iconColor(icon))
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(24.dp(), 24.dp()))
            card.addView(Ui.text(this, label, 13f, true).apply {
                setPadding(0, 4.dp(), 0, 0)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            return card
        }
        val bottomRow = Ui.row(this).apply {
            setPadding(12.dp(), 8.dp(), 12.dp(), 10.dp())
            setBackgroundColor(Ui.bg)
        }
        bottomRow.addView(
            bottomAction(UiStrings.s(com.familyrecipes.android.R.string.ui_402b79ad66), R.drawable.ic_scan_square) {
                showScanMenu()
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 6.dp() })
        bottomRow.addView(
            bottomAction(UiStrings.s(com.familyrecipes.android.R.string.ui_e366ccf155), R.drawable.ic_settings) {
                startActivity(Intent(this, com.familyrecipes.android.ui.settings.SettingsActivity::class.java))
            },
            LinearLayout.LayoutParams(0, -2, 1f))
        val panelRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.bg)
        }
        panelRoot.addView(Ui.scroll(this, panel), LinearLayout.LayoutParams(-1, 0, 1f))
        panelRoot.addView(bottomRow, LinearLayout.LayoutParams(-1, -2))
        drawer.addView(
            panelRoot,
            DrawerLayout.LayoutParams(
                minOf(272.dp(), (resources.displayMetrics.widthPixels * 0.78f).toInt()), -1, Gravity.START))
        setContentView(drawer)
        intent.getLongExtra("kitchen_id", 0L).takeIf { it > 0L }?.let { kid ->
            PreferenceManager.currentKitchenId = kid
        }
        selected =
            state?.getString("page")
                ?: when (intent.getStringExtra("navigate_to")) {
                    "fridge" -> "stock"
                    "meals" -> "meals"
                    "message" -> "messages"
                    "profile" -> "profile"
                    else -> "recipes"
                }
        updateHeaderLayout()
        drawNavigation()
        val accountChanged=state!=null && state.getLong("screen_account",screenAccount)!=screenAccount
        if(accountChanged) {
            val clear=supportFragmentManager.beginTransaction()
            supportFragmentManager.fragments.forEach {clear.remove(it)}
            clear.commitNow()
        }
        if (state == null || accountChanged) showPage(selected)
        applySearchIntent(intent)
        initializeKitchen()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    PreferenceManager.sessionRevision.collectLatest {
                        if(identityId!=PreferenceManager.userId) {
                            val previous=identityId
                            identityId=PreferenceManager.userId
                            if(previous>0) {
                                // Dispose account-specific fragments and their in-flight requests.
                                if(!PreferenceManager.isLoggedIn()) {
                                    selected="profile"
                                    Toast.makeText(this@MainActivity,getString(R.string.session_expired),Toast.LENGTH_LONG).show()
                                }
                                recreate()
                                return@collectLatest
                            }
                            refreshAvatar()
                        }
                        val account=LocalStore.account
                        kotlinx.coroutines.flow.combine(
                            LocalStore.instance.records().observe(account,"friend-invitations"),
                            LocalStore.instance.records().observe(account,"favorite-notifications"),
                            LocalStore.instance.records().observe(account,"tag-notifications"),
                            com.familyrecipes.android.data.local.GroupCache.observe(account)
                        ) { _,_,_,groups -> groups }.collect { groups ->
                            val count=if(PreferenceManager.isLoggedIn() && account==LocalStore.account)
                                FriendInvitations.incoming(FriendInvitations.cached(account),PreferenceManager.userId).size +
                                com.familyrecipes.android.data.local.FavoriteNotifications.cached(account).unread +
                                com.familyrecipes.android.data.local.TagNotifications.cached(account).unread +
                                groups.sumOf { it.unreadCount ?: 0 } else 0
                            if(invitationCount!=count){invitationCount=count;drawNavigation()}
                        }
                    }
                }
                launch {
                    var wasLoggedIn=PreferenceManager.isLoggedIn()
                    while(isActive) {
                        wasLoggedIn=PreferenceManager.isLoggedIn()
                        if(wasLoggedIn) {
                            try { com.familyrecipes.android.data.local.ConversationSync.refresh() } catch(e:CancellationException){throw e} catch(_:Exception){}
                            try { com.familyrecipes.android.data.local.FavoriteNotifications.sync() } catch(e:CancellationException){throw e} catch(_:Exception){}
                            try { FriendInvitations.sync() } catch(e:CancellationException){throw e} catch(_:Exception){}
                        }
                        delay(if (selected == "messages") 3_000 else 5_000)
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawer.isDrawerOpen(GravityCompat.START)) {
                    drawer.closeDrawer(GravityCompat.START)
                    lastBackAt = SystemClock.elapsedRealtime()
                    return
                }
                if (currentFocus is EditText) {
                    hideKeyboard()
                    return
                }
                val recipe = supportFragmentManager.findFragmentByTag("main:recipes") as? RecipeListFragment
                if (recipe?.exitSelection() == true) {
                    lastBackAt = SystemClock.elapsedRealtime()
                    return
                }
                val fridge = supportFragmentManager.findFragmentByTag("main:stock") as? FridgeFragment
                if (fridge?.exitSelection() == true || fridge?.exitStaplesMode() == true) {
                    lastBackAt = SystemClock.elapsedRealtime()
                    return
                }
                if (selected != "recipes") {
                    showPage("recipes")
                    lastBackAt = SystemClock.elapsedRealtime()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (lastBackAt > 0 && now - lastBackAt <= 2000) {
                    lastBackAt = 0
                    moveTaskToBack(true)
                } else {
                    lastBackAt = now
                    Toast.makeText(this@MainActivity, R.string.back_again_home, Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getLongExtra("kitchen_id", 0L).takeIf { it > 0L }?.let { kid ->
            PreferenceManager.currentKitchenId = kid
            initializeKitchen()
        }
        when(intent.getStringExtra("navigate_to")) {
            "profile" -> showPage("profile")
            "message" -> showPage("messages")
            "fridge" -> showPage("stock")
            "meals" -> {
                switchMealTab("fridge")
                showPage("meals")
            }
            "recipes" -> showPage("recipes")
        }
        applySearchIntent(intent)
    }

    /** 从标签等处打开时，直接按搜索框同样的方式展示菜谱搜索结果。 */
    private fun applySearchIntent(intent: Intent?) {
        val query = intent?.getStringExtra("search_keyword")?.trim().orEmpty()
        if (query.isEmpty()) return
        intent?.removeExtra("search_keyword")
        showPage("recipes")
        supportFragmentManager.executePendingTransactions()
        (supportFragmentManager.findFragmentByTag("main:recipes") as? RecipeListFragment)
            ?.performSearch(query)
        setRecipeSearchQuery(query)
    }

    override fun onResume(){super.onResume();lastBackAt=0;if(::kitchenLabel.isInitialized)initializeKitchen()
        com.familyrecipes.android.ui.profile.AchievementCelebration.maybeShow(this)
        maybePromptNotifications()}

    /** 群聊消息默认尽量开启：首次登录后主动弹出系统通知授权（或一次性温和引导框），也可从消息页横幅一键开启。 */
    private fun maybePromptNotifications() {
        if (!PreferenceManager.isLoggedIn()) return
        if (androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val prefs = getSharedPreferences("message-permission", 0)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed && PreferenceManager.isLoggedIn()) {
                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }, 450)
            return
        }
        val guideKey = "guide_shown:${PreferenceManager.userId}"
        if (!prefs.getBoolean(guideKey, false)) {
            prefs.edit().putBoolean(guideKey, true).apply()
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed &&
                    PreferenceManager.isLoggedIn() &&
                    !androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
                ) {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.notify_prompt_title)
                        .setMessage(R.string.notify_prompt_body)
                        .setPositiveButton(R.string.notify_prompt_enable) { _, _ -> requestEnableNotifications() }
                        .setNegativeButton(R.string.update_later, null)
                        .show()
                }
            }, 600)
        }
    }

    fun requestEnableNotifications() {
        if (androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val prefs = getSharedPreferences("message-permission", 0)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            (!prefs.getBoolean("asked", false) ||
                androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                    this, android.Manifest.permission.POST_NOTIFICATIONS))
        ) {
            prefs.edit().putBoolean("asked", true).apply()
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val intent = if (android.os.Build.VERSION.SDK_INT >= 26) {
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            } else {
                Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$packageName")
                )
            }
            startActivity(intent)
        }
    }

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", selected)
        out.putLong("screen_account",screenAccount)
        out.putString("pending_page", pendingPage)
        out.putParcelable("pending_launch", pendingLaunch)
        out.putBoolean("pending_kitchen", pendingNeedsKitchen)
        out.putString("pending_sources", pendingSources)
        out.putString("meal_tab", mealTab)
    }

    fun showPage(page: String) {
        if (page in setOf("stock", "meals", "messages") && !PreferenceManager.isLoggedIn()) {
            pendingPage = page
            showPage("profile")
            return
        }
        selected = page
        updateHeaderLayout()
        val fragment: Fragment =
            when (page) {
                "stock" -> FridgeFragment().apply {
                    pendingStorageFilter?.let { storage ->
                        arguments = Bundle().apply { putString("storage", storage) }
                    }
                }
                "meals" -> MealFragment()
                "messages" -> MessageFragment()
                "profile" -> ProfileFragment()
                else -> RecipeListFragment().apply {
                    if (page == "recipes") pendingSources?.let { value ->
                        arguments = Bundle().apply { putString("sources", value) }
                    }
                }
            }
        val tag = "main:$page"
        val transaction = supportFragmentManager.beginTransaction()
        supportFragmentManager.fragments.forEach { transaction.hide(it);transaction.setMaxLifecycle(it,Lifecycle.State.STARTED) }
        supportFragmentManager.fragments.filter { it.tag != tag }.forEach {
            (it as? RecipeListFragment)?.exitSelection()
            (it as? FridgeFragment)?.exitSelection()
        }
        val found = supportFragmentManager.findFragmentByTag(tag)
        if (found == null) transaction.add(container.id, fragment, tag) else transaction.show(found)
        transaction.setMaxLifecycle(found ?: fragment,Lifecycle.State.RESUMED)
        transaction.commit()
        if(page=="meals") {
            supportFragmentManager.executePendingTransactions()
            (supportFragmentManager.findFragmentByTag(tag) as? MealFragment)?.showTab(mealTab)
        }
        if(page=="recipes"){
            supportFragmentManager.executePendingTransactions()
            val list=(supportFragmentManager.findFragmentByTag(tag) as? RecipeListFragment)
            pendingSources?.let { list?.applySources(it) }
            pendingSources=null
            setRecipeSearchQuery(list?.currentQuery().orEmpty())
        }
        if(page=="stock") {
            supportFragmentManager.executePendingTransactions()
            val fridge = supportFragmentManager.findFragmentByTag(tag) as? FridgeFragment
            pendingStorageFilter?.let { storage ->
                fridge?.applyStorageFilter(storage)
                pendingStorageFilter = null
            }
            inventorySearch.setText(fridge?.externalQueryText().orEmpty())
        } else hideKeyboard()
        if(page=="messages") {
            supportFragmentManager.executePendingTransactions()
            val messages = supportFragmentManager.findFragmentByTag(tag) as? MessageFragment
            messageSearch.setText(messages?.currentQuery().orEmpty())
        }
        drawNavigation()
    }

    private fun hideKeyboard() {
        val manager = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        val token = (currentFocus ?: window.decorView).windowToken
        manager.hideSoftInputFromWindow(token, 0)
        currentFocus?.clearFocus()
    }

    private fun updateHeaderLayout() {
        recipeSearch.visibility=if(selected=="recipes")android.view.View.VISIBLE else android.view.View.GONE
        inventorySearch.visibility=if(selected=="stock")android.view.View.VISIBLE else android.view.View.GONE
        stockScanBtn.visibility=if(selected=="stock")android.view.View.VISIBLE else android.view.View.GONE
        messageSearch.visibility=if(selected=="messages")android.view.View.VISIBLE else android.view.View.GONE
        messageScanBtn.visibility=if(selected=="messages")android.view.View.VISIBLE else android.view.View.GONE
        mealOrderTab.visibility=android.view.View.GONE
        mealPrepTab.visibility=android.view.View.GONE
        mealModeSwitch.visibility=if(selected=="meals")android.view.View.VISIBLE else android.view.View.GONE
        // 在「菜谱」「消息」「我的」页保留右上角头像；「库存」让位给最右扫码拓宽搜索栏，「安排」让给「冰箱门|备菜单」切换器
        avatar.visibility=if(selected in setOf("recipes","messages","profile"))android.view.View.VISIBLE else android.view.View.GONE
        headerSpacer.visibility=if(selected in setOf("recipes","stock","messages"))android.view.View.GONE else android.view.View.VISIBLE
        val showKitchen = selected in setOf("recipes", "stock", "meals")
        kitchenLabel.visibility = if(showKitchen) android.view.View.VISIBLE else android.view.View.INVISIBLE
        kitchenLabel.layoutParams=LinearLayout.LayoutParams(if(showKitchen)96.dp() else 0,-2,0f)
        refreshMealTabStyle()
    }

    /** 从「安排」冰箱上下门拉手跳到「库存」，自动带上「冷藏」或「冷冻」筛选与对应冰箱内舱背景。 */
    fun openStockWithStorageFilter(storage: String) {
        pendingStorageFilter = storage
        showPage("stock")
        container.alpha = 0.78f
        container.translationX = 12.dp().toFloat()
        container.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(210)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    /** 「安排」顶部切换：fridge（冰箱门拟态视图） | list（备菜单全量状态列表）。 */
    fun switchMealTab(value: String) {
        mealTab = if (value == "list" || value == "prep") "list" else "fridge"
        refreshMealTabStyle()
        supportFragmentManager.executePendingTransactions()
        (supportFragmentManager.findFragmentByTag("main:meals") as? MealFragment)?.showTab(mealTab)
    }

    private fun refreshMealTabStyle() {
        if (!::mealFridgeSeg.isInitialized) return
        fun styleSeg(tv: TextView, active: Boolean) {
            if (active) {
                tv.setTextColor(Ui.onBlue)
                tv.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Ui.blue)
                    cornerRadius = 15.dp().toFloat()
                }
            } else {
                tv.setTextColor(Ui.muted)
                tv.background = null
            }
        }
        styleSeg(mealFridgeSeg, mealTab == "fridge")
        styleSeg(mealListSeg, mealTab == "list")
    }

    fun setRecipeSearchQuery(query:String) {
        recipeSearch.text=query.ifBlank{getString(R.string.recipe_search_short)}
        recipeSearch.contentDescription=getString(R.string.recipe_search_short)+if(query.isBlank())"" else ": $query"
    }

    private fun openRecipeSearch() {
        supportFragmentManager.executePendingTransactions()
        val recipes=supportFragmentManager.findFragmentByTag("main:recipes") as? RecipeListFragment ?: return
        val historyPrefs = getSharedPreferences("recipe-search-history", 0)
        fun readHistory(): List<String> =
            historyPrefs.getString("recent", "").orEmpty()
                .split("\n").map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
        fun saveHistory(q: String) {
            if (q.isBlank()) return
            val updated = (listOf(q.trim()) + readHistory()).distinct().take(6)
            historyPrefs.edit().putString("recent", updated.joinToString("\n")).apply()
        }

        val input=Ui.field(this,getString(R.string.recipe_search_short),recipes.currentQuery()).apply {
            setSingleLine(true);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            filters=arrayOf(android.text.InputFilter.LengthFilter(100))
            selectAll()
        }
        val hintsHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 10.dp(), 0, 0)
        }
        val recentHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8.dp(), 0, 0)
        }
        val box=Ui.box(this,20).apply{
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            addView(input)
            addView(hintsHost)
            addView(recentHost)
        }
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.recipe_search_short).setView(box)
            .setPositiveButton(R.string.recipe_search_short){_,_->
                val q = input.text.toString().trim()
                saveHistory(q)
                recipes.performSearch(q)
            }
            .setNeutralButton(R.string.recipe_search_clear){_,_->recipes.performSearch("")}
            .setNegativeButton(android.R.string.cancel,null).create()

        fun buildChipStrip(items: List<Pair<String, String>>): HorizontalScrollView {
            val hsv = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val row = Ui.row(this).apply { setPadding(0, 4.dp(), 0, 2.dp()) }
            items.forEach { (label, query) ->
                val chip = Ui.pillButton(this, label) {
                    saveHistory(query)
                    recipes.performSearch(query)
                    dialog.dismiss()
                }
                row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 6.dp() })
            }
            hsv.addView(row)
            return hsv
        }

        val recents = readHistory()
        if (recents.isNotEmpty()) {
            recentHost.addView(Ui.text(this, getString(R.string.recipe_search_recent), 12f, true).apply {
                setTextColor(Ui.muted)
            })
            recentHost.addView(buildChipStrip(recents.map { it to it }))
        }

        // 异步拉取冰箱现有生鲜、临期食材、公告板关键词与饭点灵感胶囊
        lifecycleScope.launch {
            try {
                val activeKitchenId = if (PreferenceManager.isLoggedIn()) PreferenceManager.currentKitchenId else null
                val hints = Ui.data(ApiClient.getService().recipeSearchHints(activeKitchenId))
                if (dialog.isShowing && hints.isNotEmpty()) {
                    hintsHost.removeAllViews()
                    hintsHost.addView(Ui.text(this@MainActivity, getString(R.string.recipe_search_inspirations), 12f, true).apply {
                        setTextColor(Ui.primaryDark)
                    })
                    hintsHost.addView(buildChipStrip(hints.map { it.label to it.query }))
                }
            } catch (_: Exception) {
            }
        }

        input.setOnEditorActionListener {_,action,_->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){
                val q = input.text.toString().trim()
                saveHistory(q)
                recipes.performSearch(q)
                dialog.dismiss()
                true
            }else false
        }
        dialog.setOnShowListener{input.requestFocus();dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)}
        dialog.show()
    }

    private fun drawNavigation() {
        bottom.removeAllViews()
        listOf(
                Triple("recipes", UiStrings.s(com.familyrecipes.android.R.string.ui_ad237159d7), R.drawable.ic_book_outline),
                Triple("stock", UiStrings.s(com.familyrecipes.android.R.string.ui_0eac8802de), R.drawable.ic_inventory_outline),
                Triple("add", "＋", R.drawable.ic_add_circle),
                Triple("meals", UiStrings.s(com.familyrecipes.android.R.string.ui_769ef5ab61), R.drawable.ic_calendar),
                Triple("messages", UiStrings.s(com.familyrecipes.android.R.string.ui_ff692f04ac), R.drawable.ic_message))
            .forEach { (page, label, icon) ->
                val selectedItem = page == selected
                val add = page == "add"
                val b =
                    androidx.appcompat.widget.AppCompatButton(this).apply {
                        text = when {
                            add -> "＋"
                            page == "messages" && invitationCount > 0 ->
                                "$label · ${if (invitationCount > 99) "99+" else invitationCount}"
                            else -> label
                        }
                        isAllCaps = false
                        textSize = if (add) 22f else 11.2f
                        // Roboto has a real bold face; some devices only ship a regular
                        // "sans-serif-rounded", which made the previous request look unchanged.
                        typeface = android.graphics.Typeface.create(
                            "sans-serif", android.graphics.Typeface.BOLD)
                        paint.isFakeBoldText = !add
                        letterSpacing = if (add) 0f else 0.01f
                        minimumWidth = 0
                        minWidth = 0
                        minimumHeight = 44.dp()
                        minHeight = 44.dp()
                        includeFontPadding = false
                        gravity = Gravity.CENTER
                        stateListAnimator = null
                        setTextColor(
                            when {
                                add -> Ui.onBlue
                                selectedItem -> Ui.primaryDark
                                else -> Ui.ink
                            })
                        background =
                            android.graphics.drawable.GradientDrawable().apply {
                                cornerRadius = if (add) 21.dp().toFloat() else 16.dp().toFloat()
                                setColor(
                                    when {
                                        add -> Ui.blue
                                        selectedItem -> Ui.selectedSurface
                                        else -> android.graphics.Color.TRANSPARENT
                                    })
                                if (add) setStroke(1.dp(), Ui.primaryDark)
                                else if (selectedItem) setStroke(1.dp(), Ui.blue)
                            }
                        if (!add) {
                            val d =
                                androidx.core.content.ContextCompat.getDrawable(
                                        this@MainActivity, icon)!!
                                    .mutate()
                            d.setTint(Ui.iconColor(icon))
                            d.setBounds(0, 0, 19.dp(), 19.dp())
                            setCompoundDrawables(null, d, null, null)
                            compoundDrawablePadding = 1.dp()
                        }
                        setPadding(0, if (add) 0 else 1.dp(), 0, if (add) 0 else 1.dp())
                        contentDescription = if (add) getString(R.string.ui_b58c7549c0) else label
                        setOnClickListener { if (add) showAddMenu() else showPage(page) }
                    }
                bottom.addView(
                    b,
                    if (add)
                        LinearLayout.LayoutParams(42.dp(), 42.dp())
                            .apply { setMargins(6.dp(), 0, 6.dp(), 0) }
                    else
                        LinearLayout.LayoutParams(0, 46.dp(), 1f)
                            .apply { setMargins(1.dp(), 0, 1.dp(), 0) })
            }
    }

    private fun showAddMenu() {
        val dialog = BottomSheetDialog(this)
        val box = Ui.box(this, 16)
        box.addView(Ui.text(this, UiStrings.s(com.familyrecipes.android.R.string.ui_26bb841878), 19f, true).apply {
            setPadding(4.dp(), 0, 4.dp(), 8.dp())
        })
        listOf(
            Triple(R.string.ui_ad237159d7, R.drawable.ic_book_outline, "recipe"),
            Triple(R.string.ui_43589f00eb, R.drawable.ic_ui_produce, "ingredient"),
            Triple(R.string.ui_d85522beda, R.drawable.ic_ui_order, "order"),
            Triple(R.string.ui_90e2746c75, R.drawable.ic_ui_prep, "prep")
        ).chunked(2).forEach { pair ->
            val row = Ui.row(this)
            pair.forEach { (label, icon, kind) ->
                row.addView(
                    Ui.tile(this, getString(label), icon, Ui.surface) {
                        dialog.dismiss()
                        val target = when (kind) {
                            "ingredient" -> Intent(this, AddIngredientActivity::class.java)
                            "recipe" -> Intent(this, EditRecipeActivity::class.java)
                            else -> Intent(this, MealEditorActivity::class.java).putExtra("kind", kind)
                        }
                        openAuthorized(target, true)
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply {
                        setMargins(4.dp(), 4.dp(), 4.dp(), 4.dp())
                    })
            }
            box.addView(row)
        }
        dialog.setContentView(box)
        dialog.show()
    }

    fun refreshAvatar() {
        avatar.removeAllViews()
        avatar.addView(com.familyrecipes.android.ui.design.UserAvatar.current(this,this),FrameLayout.LayoutParams(-1,-1))
    }

    private fun updateCurrentKitchen(name: String) {
        currentKitchenName = name
        val display=UiStrings.kitchenName(name)
        kitchenLabel.text = "$display ▾"
        kitchenLabel.contentDescription=display
    }

    private fun showSwitchKitchenDialog() {
        if (!com.familyrecipes.android.util.AuthUtil.requireLogin(this)) return
        lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getKitchens()
                check(response.isSuccessful && response.body()?.code == 200)
                val kitchens = response.body()?.data.orEmpty()
                val popup=androidx.appcompat.widget.ListPopupWindow(this@MainActivity)
                popup.anchorView=kitchenLabel
                popup.width=280.dp()
                popup.height=minOf(kitchens.size*56.dp()+8.dp(),320.dp())
                val anchorLocation=IntArray(2)
                kitchenLabel.getLocationOnScreen(anchorLocation)
                popup.horizontalOffset=16.dp()-anchorLocation[0]
                popup.isModal=true
                popup.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(Ui.surface)
                    cornerRadius=18.dp().toFloat()
                    setStroke(1.dp(), Ui.pale)
                })
                popup.verticalOffset=6.dp()
                popup.setAdapter(object : ArrayAdapter<Kitchen>(this@MainActivity, 0, kitchens) {
                    override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                        val kitchen=getItem(position)!!
                        val active=kitchen.id==PreferenceManager.currentKitchenId
                        return Ui.row(this@MainActivity).apply {
                            setPadding(12.dp(),6.dp(),12.dp(),6.dp())
                            minimumHeight=56.dp()
                            setBackgroundColor(if(active) Ui.pale else Ui.surface)
                            val icon=ImageView(context).apply {
                                setImageResource(R.drawable.ic_ui_kitchen)
                                imageTintList=android.content.res.ColorStateList.valueOf(Ui.blue)
                                setPadding(8.dp(),8.dp(),8.dp(),8.dp())
                                background=android.graphics.drawable.GradientDrawable().apply {
                                    setColor(if(active) Ui.surface else Ui.pale)
                                    cornerRadius=12.dp().toFloat()
                                }
                            }
                            addView(icon, LinearLayout.LayoutParams(32.dp(),32.dp()))
                            val words=Ui.box(context,0).apply {
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                setPadding(10.dp(),0,6.dp(),0)
                                addView(Ui.text(context,UiStrings.kitchenName(kitchen.name),15f,true).apply {setPadding(0,0,0,2.dp());setTextColor(Ui.blue);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
                                addView(Ui.text(context,UiStrings.kitchenName(kitchen.groupName.orEmpty()),12f).apply {setPadding(0,0,0,0);setTextColor(Ui.muted);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
                            }
                            addView(words,LinearLayout.LayoutParams(0,-2,1f))
                            if(active) addView(Ui.text(context,"✓",18f,true).apply {setTextColor(Ui.blue)})
                        }
                    }
                })
                popup.setOnItemClickListener{_,_,index,_->popup.dismiss();if(kitchens[index].id!=PreferenceManager.currentKitchenId)selectKitchen(kitchens[index])}
                popup.show()
                popup.listView?.apply {
                    background=android.graphics.drawable.GradientDrawable().apply {
                        setColor(Ui.surface)
                        cornerRadius=18.dp().toFloat()
                    }
                    clipToOutline=true
                }

            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_6610d96cd4), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun selectKitchen(kitchen: Kitchen) {
        PreferenceManager.saveCurrentKitchen(kitchen.id, kitchen.name)
        PreferenceManager.currentGroupId = kitchen.groupId
        updateCurrentKitchen(kitchen.name)
        // Recreate the visible screen, cancelling requests for the previous kitchen.
        recreate()
    }

    fun openAuthorized(target:Intent, needsKitchen:Boolean=false) {
        pendingLaunch=target;pendingNeedsKitchen=needsKitchen
        if(!PreferenceManager.isLoggedIn()){showPage("profile");return}
        if(needsKitchen && PreferenceManager.currentKitchenId==null) initializeKitchen() else continuePendingAction()
    }

    fun onAuthenticated() {
        if(intent.getBooleanExtra("return_to_caller",false)){finish();return}
        maybePromptNotifications()
        if(PreferenceManager.currentKitchenId==null) initializeKitchen() else continuePendingAction()
    }

    private fun continuePendingAction() {
        if(!PreferenceManager.isLoggedIn())return
        if(pendingNeedsKitchen && PreferenceManager.currentKitchenId==null)return
        pendingLaunch?.let { target -> pendingLaunch=null;pendingNeedsKitchen=false;startActivity(target);return }
        pendingPage?.let { page -> pendingPage=null;showPage(page) }
    }

    /** No “what do you want to scan?” question: show the two actions directly. */
    private fun showScanMenu() {
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val root = Ui.box(this, 16)
        root.addView(Ui.text(this, getString(R.string.ui_402b79ad66), 19f, true).apply {
            setPadding(4.dp(), 0, 4.dp(), 8.dp())
        })
        val row = Ui.row(this)
        val receipt = Ui.tile(this, getString(R.string.scan_receipt_quick), R.drawable.ic_scan_square, Ui.surface) {
            dialog.dismiss()
            openAuthorized(Intent(this, ReceiptActivity::class.java).putExtra("mode", "receipt"), true)
        }
        val friend = Ui.tile(this, getString(R.string.scan_friend_quick), R.drawable.ic_scan_qr, Ui.surface) {
            dialog.dismiss()
            openAuthorized(Intent(this, com.familyrecipes.android.ui.social.ScanQRActivity::class.java))
        }
        row.addView(receipt, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4.dp(), 4.dp(), 4.dp(), 4.dp()) })
        row.addView(friend, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(4.dp(), 4.dp(), 4.dp(), 4.dp()) })
        root.addView(row)
        dialog.setContentView(root)
        dialog.show()
    }

    fun initializeKitchen() {
        if (!PreferenceManager.isLoggedIn() || kitchenJob?.isActive == true) return
        val userId = PreferenceManager.userId
        val selectedId = PreferenceManager.currentKitchenId
        kitchenJob = lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getKitchens()
                check(response.isSuccessful && response.body()?.code == 200)
                // Ignore a stale response after switching account or kitchen.
                if (PreferenceManager.userId != userId ||
                    !PreferenceManager.isLoggedIn() ||
                    PreferenceManager.currentKitchenId != selectedId)
                    return@launch
                val kitchens = response.body()?.data.orEmpty()
                val kitchen =
                    kitchens.find { it.id == selectedId }
                        ?: kitchens.firstOrNull()
                        ?: error(UiStrings.s(com.familyrecipes.android.R.string.ui_d2ff29c1f6))
                if (kitchen.id != selectedId && selectedId != null) selectKitchen(kitchen)
                else {
                    PreferenceManager.saveCurrentKitchen(kitchen.id, kitchen.name)
                    PreferenceManager.currentGroupId = kitchen.groupId
                    updateCurrentKitchen(kitchen.name)
                    (supportFragmentManager.findFragmentByTag("main:meals") as? MealFragment)?.reload()
                    (supportFragmentManager.findFragmentByTag("main:recipes") as? RecipeListFragment)?.onKitchenReady()
                    continuePendingAction()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                if(pendingLaunch!=null || pendingPage!=null) {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                        .setMessage(R.string.kitchen_retry_message).setPositiveButton(R.string.ui_729a79fdf0){_,_-> kitchenJob=null;initializeKitchen()}
                        .setNegativeButton(android.R.string.cancel,null).show()
                }
            }
        }
    }
}
