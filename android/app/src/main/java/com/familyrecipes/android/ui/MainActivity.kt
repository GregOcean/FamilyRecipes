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
    private var kitchenJob: Job? = null
    private var selected = "recipes"
    private var lastBackAt = 0L
    private var mealTab = "prep"
    private var currentKitchenName = UiStrings.s(com.familyrecipes.android.R.string.ui_056b3fdd26)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.post { com.familyrecipes.android.ui.update.UpdateChecker.maybePrompt(this) }
        pendingPage = state?.getString("pending_page")
        pendingLaunch = state?.getParcelable("pending_launch")
        pendingNeedsKitchen = state?.getBoolean("pending_kitchen") ?: false
        pendingSources = state?.getString("pending_sources")
        mealTab = if (state?.getString("meal_tab") == "order") "order" else "prep"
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
        headerSpacer = android.view.View(this)
        top.addView(headerSpacer, LinearLayout.LayoutParams(0, 1, 1f))
        mealOrderTab = Ui.button(this, UiStrings.s(com.familyrecipes.android.R.string.ui_d85522beda)) { switchMealTab("order") }.apply {
            isAllCaps=false;textSize=13f;minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0
            cornerRadius=24.dp()
            setPadding(12.dp(),0,12.dp(),0)
            visibility=android.view.View.GONE
        }
        mealPrepTab = Ui.button(this, UiStrings.s(com.familyrecipes.android.R.string.ui_90e2746c75)) { switchMealTab("prep") }.apply {
            isAllCaps=false;textSize=13f;minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0
            cornerRadius=24.dp()
            setPadding(12.dp(),0,12.dp(),0)
            visibility=android.view.View.GONE
        }
        top.addView(mealPrepTab, LinearLayout.LayoutParams(0, 38.dp(), 1f).apply { gravity=Gravity.CENTER_VERTICAL; marginEnd=3.dp() })
        top.addView(mealOrderTab, LinearLayout.LayoutParams(0, 38.dp(), 1f).apply { gravity=Gravity.CENTER_VERTICAL; marginEnd=8.dp() })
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
        val panel = Ui.box(this,12)
        fun section(label: String) {
            panel.addView(Ui.text(this, label, 13f, true).apply {
                setTextColor(Ui.muted)
                setPadding(8.dp(), 14.dp(), 8.dp(), 6.dp())
            })
        }
        fun entry(title: String, icon: Int, action: () -> Unit) {
            panel.addView(Ui.entry(this, title, "", icon) {
                drawer.closeDrawers()
                action()
            })
        }
        section(getString(R.string.nav_section_family))
        entry(getString(R.string.nav_friend_invites), R.drawable.ic_friends) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.social.FriendsListActivity::class.java))
        }
        entry(UiStrings.s(com.familyrecipes.android.R.string.nav_kitchen), R.drawable.ic_ui_kitchen) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.settings.ManagementActivity::class.java))
        }
        entry(UiStrings.s(com.familyrecipes.android.R.string.nav_groups), R.drawable.ic_groups) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.settings.ManagementActivity::class.java).putExtra("groups", true))
        }
        section(getString(R.string.nav_section_mine))
        entry(R.string.my_recipes.let { getString(it) }, R.drawable.ic_book_outline) {
            pendingSources = "created"
            if (!PreferenceManager.isLoggedIn()) {
                pendingPage = "recipes"
                showPage("profile")
            } else showPage("recipes")
        }
        entry(getString(com.familyrecipes.android.R.string.cooking_records_title), R.drawable.ic_clock_filled) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.recipe.CookingRecordsActivity::class.java))
        }
        entry(getString(R.string.preferences_title), R.drawable.ic_tag_note) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.profile.PreferencesActivity::class.java))
        }
        entry(getString(com.familyrecipes.android.R.string.achievements_title), R.drawable.ic_trophy) {
            openAuthorized(Intent(this, com.familyrecipes.android.ui.profile.AchievementsActivity::class.java))
        }
        entry(UiStrings.s(com.familyrecipes.android.R.string.ui_5ac95e3cdd), R.drawable.ic_history) {
            startActivity(Intent(this, com.familyrecipes.android.ui.recipe.RecipeHistoryActivity::class.java))
        }
        entry(getString(R.string.nav_my_orders), R.drawable.ic_ui_order) {
            mealTab = "order"
            showPage("meals")
        }
        entry(getString(R.string.nav_my_prep), R.drawable.ic_ui_prep) {
            mealTab = "prep"
            showPage("meals")
        }
        section(getString(R.string.nav_section_learn))
        entry(getString(R.string.learning_beginner), R.drawable.ic_book_outline) {
            startActivity(Intent(this, com.familyrecipes.android.ui.settings.LearningActivity::class.java).putExtra("section", "beginner"))
        }
        entry(getString(R.string.learning_advanced), R.drawable.ic_recommend) {
            startActivity(Intent(this, com.familyrecipes.android.ui.settings.LearningActivity::class.java).putExtra("section", "advanced"))
        }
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
        selected =
            state?.getString("page")
                ?: when (intent.getStringExtra("navigate_to")) {
                    "fridge" -> "stock"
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
                        delay(5_000)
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
                if (fridge?.exitSelection() == true) {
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
        when(intent.getStringExtra("navigate_to")) {
            "profile" -> showPage("profile")
            "message" -> showPage("messages")
            "fridge" -> showPage("stock")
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
        com.familyrecipes.android.ui.profile.AchievementCelebration.maybeShow(this)}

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
                "stock" -> FridgeFragment()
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
        messageSearch.visibility=if(selected=="messages")android.view.View.VISIBLE else android.view.View.GONE
        val showMealTabs = selected == "meals"
        mealOrderTab.visibility=if(showMealTabs)android.view.View.VISIBLE else android.view.View.GONE
        mealPrepTab.visibility=if(showMealTabs)android.view.View.VISIBLE else android.view.View.GONE
        // Pages without a search field or meal tabs use the spacer so the avatar stays at the top right.
        headerSpacer.visibility=if(selected in setOf("recipes","stock","messages","meals"))android.view.View.GONE else android.view.View.VISIBLE
        // Show kitchen label for both recipes and stock pages
        val showKitchen = selected=="recipes" || selected=="stock"
        kitchenLabel.visibility = if(showKitchen) android.view.View.VISIBLE else android.view.View.INVISIBLE
        kitchenLabel.layoutParams=LinearLayout.LayoutParams(if(showKitchen)96.dp() else 0,-2,0f)
        refreshMealTabStyle()
    }

    /** 点菜/备菜由顶部按钮和页面左右滑动共同控制。 */
    fun switchMealTab(value: String) {
        mealTab = if (value == "prep") "prep" else "order"
        refreshMealTabStyle()
        supportFragmentManager.executePendingTransactions()
        (supportFragmentManager.findFragmentByTag("main:meals") as? MealFragment)?.showTab(mealTab)
    }

    private fun refreshMealTabStyle() {
        if (!::mealOrderTab.isInitialized) return
        listOf(mealOrderTab to "order", mealPrepTab to "prep").forEach { (button, key) ->
            val active = key == mealTab
            button.setTextColor(if (active) Ui.onBlue else Ui.ink)
            button.typeface = android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.BOLD)
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(if (active) Ui.blue else Ui.surface)
            button.strokeWidth = 1.dp()
            button.strokeColor = android.content.res.ColorStateList.valueOf(
                if (active) Ui.primaryDark else Ui.outline)
        }
    }

    fun setRecipeSearchQuery(query:String) {
        recipeSearch.text=query.ifBlank{getString(R.string.recipe_search_short)}
        recipeSearch.contentDescription=getString(R.string.recipe_search_short)+if(query.isBlank())"" else ": $query"
    }

    private fun openRecipeSearch() {
        supportFragmentManager.executePendingTransactions()
        val recipes=supportFragmentManager.findFragmentByTag("main:recipes") as? RecipeListFragment ?: return
        val input=Ui.field(this,getString(R.string.recipe_search_short),recipes.currentQuery()).apply {
            setSingleLine(true);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            filters=arrayOf(android.text.InputFilter.LengthFilter(100))
            selectAll()
        }
        val box=Ui.box(this,24).apply{
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            addView(input)
        }
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.recipe_search_short).setView(box)
            .setPositiveButton(R.string.recipe_search_short){_,_->recipes.performSearch(input.text.toString().trim())}
            .setNeutralButton(R.string.recipe_search_clear){_,_->recipes.performSearch("")}
            .setNegativeButton(android.R.string.cancel,null).create()
        input.setOnEditorActionListener {_,action,_->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){recipes.performSearch(input.text.toString().trim());dialog.dismiss();true}else false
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
        val box = Ui.box(this)
        box.addView(Ui.text(this, UiStrings.s(com.familyrecipes.android.R.string.ui_26bb841878), 23f, true))
        listOf(
            Triple(R.string.ui_43589f00eb, R.drawable.ic_ui_produce, "ingredient"),
            Triple(R.string.ui_ad237159d7, R.drawable.ic_book_outline, "recipe"),
            Triple(R.string.ui_d85522beda, R.drawable.ic_ui_order, "order"),
            Triple(R.string.ui_90e2746c75, R.drawable.ic_ui_prep, "prep")
        ).chunked(2).forEach { pair ->
            val row = Ui.row(this)
            pair.forEach { (label, icon, kind) ->
                val tint = Ui.pale
                row.addView(
                    Ui.tile(this, getString(label), icon, tint) {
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
                                addView(Ui.text(context,kitchen.groupName.orEmpty(),12f).apply {setPadding(0,0,0,0);setTextColor(Ui.muted);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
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
        val root = Ui.box(this, 0).apply { setPadding(10.dp(), 6.dp(), 10.dp(), 12.dp()) }
        val row = Ui.row(this)
        val friend = Ui.tile(this, getString(R.string.scan_friend), R.drawable.ic_scan_qr, Ui.warm) {
            dialog.dismiss()
            openAuthorized(Intent(this, com.familyrecipes.android.ui.social.ScanQRActivity::class.java))
        }
        val receipt = Ui.tile(this, getString(R.string.scan_receipt), R.drawable.ic_ui_order, Ui.pale) {
            dialog.dismiss()
            openAuthorized(Intent(this, ReceiptActivity::class.java).putExtra("mode", "receipt"), true)
        }
        row.addView(friend, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 4.dp() })
        row.addView(receipt, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 4.dp() })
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
