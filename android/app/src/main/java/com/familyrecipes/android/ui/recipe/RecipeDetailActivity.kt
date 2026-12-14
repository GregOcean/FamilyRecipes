package com.familyrecipes.android.ui.recipe

import com.familyrecipes.android.ui.design.UiStrings
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.model.Recipe
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.ActivityRecipeDetailBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import com.familyrecipes.android.ui.design.Ui

/**
 * 菜谱详情页
 */
class RecipeDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRecipeDetailBinding
    private var recipeId: Long = 0
    private var recipe: Recipe? = null
    private var loadJob:Job?=null
    private var loadedContext=""
    private var loadedAccount=""
    private var commentsJob:Job?=null
    private var familyPreferencesJob:Job?=null
    private var diaryJob:Job?=null
    private var pendingAction:(()->Unit)?=null
    private var reactionBusy=false
    private var externalLinkAdapter: ExternalLinkDetailAdapter? = null
    private var restaurantLinkAdapter: ExternalLinkDetailAdapter? = null
    private var stapleMatchJob:Job?=null
    private val stapleBadgeHosts=mutableMapOf<Long,MutableList<android.widget.LinearLayout>>()
    private fun Int.dp()=(this*resources.displayMetrics.density).toInt()
    private val contextKey get()="${com.familyrecipes.android.data.local.LocalStore.account}:${ApiClient.contentLanguage()}"
    private val editLauncher=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        if(it.resultCode==RESULT_OK)loadRecipeDetail()
    }

    companion object {
        const val EXTRA_RECIPE_ID = "recipe_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        try {
            binding = ActivityRecipeDetailBinding.inflate(layoutInflater)
            setContentView(binding.root)

            recipeId = intent.getLongExtra(EXTRA_RECIPE_ID, 0)
            
            setupToolbar()
            loadRecipeDetail()
        } catch (e: Exception) {
            e.printStackTrace()
            Ui.toast(this,e)
            finish()
        }
    }

    override fun onResume(){
        super.onResume()
        updateStartCookingLabel()
        if(::binding.isInitialized && ((recipe!=null && loadedContext!=contextKey) || (pendingAction!=null && PreferenceManager.isLoggedIn()))) {
            if(loadedAccount!=com.familyrecipes.android.data.local.LocalStore.account){recipe=null;binding.contentLayout.visibility=View.GONE}
            loadRecipeDetail()
        }
    }
    private fun authenticated(action:()->Unit) {
        if(com.familyrecipes.android.util.AuthUtil.requireLogin(this))action() else pendingAction=action
    }
    private fun returnUpdatedRecipe() {
        recipe?.let{setResult(RESULT_OK,android.content.Intent().putExtra("updated_recipe",com.google.gson.Gson().toJson(it)))}
    }

    private fun checkCookingDiary(entry: View) {
        diaryJob?.cancel()
        if (!PreferenceManager.isLoggedIn()) return
        diaryJob = lifecycleScope.launch {
            try {
                val records = Ui.data(ApiClient.getService().allCookingRecords(recipeId))
                entry.visibility = if (records.isNotEmpty()) View.VISIBLE else View.GONE
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                entry.visibility = View.GONE
            }
        }
    }

    private fun difficultyLabel(value:Int):String = when(value) {
        1 -> UiStrings.s(com.familyrecipes.android.R.string.enum_d517acb6)
        2 -> UiStrings.s(com.familyrecipes.android.R.string.enum_bee8c357)
        3 -> UiStrings.s(com.familyrecipes.android.R.string.enum_24ebacb2)
        4 -> UiStrings.s(com.familyrecipes.android.R.string.enum_de4d8ec4)
        5 -> UiStrings.s(com.familyrecipes.android.R.string.enum_d6f39fd5)
        else -> UiStrings.s(com.familyrecipes.android.R.string.ui_1622dc9b6b)
    }

    private fun shareRecipeLink(recipe:Recipe) {
        lifecycleScope.launch {
            try {
                android.widget.Toast.makeText(this@RecipeDetailActivity,
                    getString(R.string.recipe_share_link_creating), android.widget.Toast.LENGTH_SHORT).show()
                val share=Ui.data(ApiClient.getService().publicShareRecipe(recipe.id ?: recipeId))
                val url=ApiClient.publicShareUrl(share.path)
                val message=buildString {
                    append(recipe.name)
                    append('\n')
                    append(url)
                    append("\n\n")
                    append(getString(R.string.recipe_share_signature))
                }
                val send=android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type="text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT,recipe.name)
                    putExtra(android.content.Intent.EXTRA_TEXT,message)
                }
                startActivity(android.content.Intent.createChooser(send,getString(R.string.recipe_share_chooser)))
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { Ui.toast(this@RecipeDetailActivity,e) }
        }
    }

    /** 直接把菜谱分享给某位好友，对方会在「分享给我的」里看到，无需建群。 */
    /** 家人爱吃：勾选同家庭群的成员，首页按成员筛选即可看到这些菜。 */
    private fun editFamilyLikes(recipe: Recipe) {
        val kitchen = PreferenceManager.currentKitchenId
        if (kitchen == null || kitchen <= 0) {
            android.widget.Toast.makeText(this, getString(R.string.family_likes_kitchen), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            try {
                val members = Ui.data(ApiClient.getService().recipeLikeMembers(recipeId, kitchen))
                    .filter { it.id != PreferenceManager.userId }
                if (members.isEmpty()) {
                    android.widget.Toast.makeText(this@RecipeDetailActivity, getString(R.string.family_likes_none), android.widget.Toast.LENGTH_LONG).show()
                    return@launch
                }
                val checked = members.indices.filter { members[it].liked }.toSet()
                Ui.chooseSheet(
                    this@RecipeDetailActivity,
                    getString(R.string.family_likes_title),
                    members.map { it.displayName },
                    checked = checked,
                    multi = true,
                    showAll = false
                ) { picked ->
                    val changed = mutableListOf<Pair<Long, Boolean>>()
                    members.forEachIndexed { index, member ->
                        val now = index in picked
                        if (now != member.liked) changed += member.id to now
                    }
                    if (changed.isEmpty()) return@chooseSheet
                    lifecycleScope.launch {
                        try {
                            changed.forEach { (target, liked) ->
                                ApiClient.getService().markLikeFor(recipeId, com.familyrecipes.android.data.model.LikeForRequest(target, liked))
                            }
                            android.widget.Toast.makeText(this@RecipeDetailActivity, getString(R.string.family_likes_saved), android.widget.Toast.LENGTH_SHORT).show()
                            loadRecipeDetail()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Ui.toast(this@RecipeDetailActivity, e)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@RecipeDetailActivity, e)
            }
        }
    }

    private fun shareToFriend(recipe: Recipe) {
        lifecycleScope.launch {
            try {
                val friends = com.familyrecipes.android.ui.design.Ui.data(ApiClient.getService().getFriendsList())
                    .mapNotNull { fr ->
                        val friend = fr.friend ?: return@mapNotNull null
                        (fr.nickname?.takeIf { it.isNotBlank() } ?: friend.username) to friend.id
                    }
                if (friends.isEmpty()) {
                    android.widget.Toast.makeText(this@RecipeDetailActivity, getString(R.string.share_no_friends), android.widget.Toast.LENGTH_LONG).show()
                    return@launch
                }
                com.familyrecipes.android.ui.design.Ui.chooseSheet(
                    this@RecipeDetailActivity,
                    getString(R.string.share_to_friend),
                    friends.map { it.first }
                ) { picked ->
                    val index = picked.firstOrNull() ?: return@chooseSheet
                    val (name, friendId) = friends[index]
                    lifecycleScope.launch {
                        try {
                            ApiClient.getService().shareRecipeToUser(recipeId, mapOf("user_id" to friendId))
                            android.widget.Toast.makeText(this@RecipeDetailActivity, getString(R.string.share_to_friend_done, name), android.widget.Toast.LENGTH_LONG).show()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            com.familyrecipes.android.ui.design.Ui.toast(this@RecipeDetailActivity, e)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.familyrecipes.android.ui.design.Ui.toast(this@RecipeDetailActivity, e)
            }
        }
    }

    private fun showMoreActions(recipe:Recipe) {
        val ui=com.familyrecipes.android.ui.design.Ui
        val sheet=com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val content=ui.box(this)
        content.addView(ui.text(this,getString(R.string.recipe_more_actions),22f,true))
        fun action(label:String,icon:Int,requiresAuth:Boolean=true,run:()->Unit) {
            content.addView(ui.entry(this,label,"",icon) {
                sheet.dismiss()
                if(requiresAuth)authenticated(run) else run()
            })
        }
        action(getString(R.string.recipe_action_share_link),R.drawable.ic_share) {
            shareRecipeLink(recipe)
        }
        action(getString(R.string.share_to_friend),R.drawable.ic_ui_users) {
            shareToFriend(recipe)
        }
        action(getString(R.string.family_likes_action),R.drawable.ic_ui_users) {
            editFamilyLikes(recipe)
        }
        action(getString(R.string.ui_ad1a148b7b),R.drawable.ic_edit) {
            startActivity(android.content.Intent(this,EditRecipeActivity::class.java).putExtra("adapt_source_id",recipeId))
        }
        val known=recipe.cooks.orEmpty().any { it.id==PreferenceManager.userId }
        action(getString(if(known) R.string.ui_c07569f86e else R.string.ui_0191cf83a3),R.drawable.ic_check) {
            lifecycleScope.launch {
                try {
                    ui.ok(ApiClient.getService().setKnown(recipeId,mapOf("known" to !known)))
                    loadRecipeDetail()
                } catch(e:kotlinx.coroutines.CancellationException) { throw e }
                  catch(e:Exception) { ui.toast(this@RecipeDetailActivity,e) }
            }
        }
        listOf(Triple("order",R.string.menu_title,R.drawable.ic_calendar)).forEach { (kind,label,icon) ->
            action(getString(label),icon) {
                startActivity(android.content.Intent(this,com.familyrecipes.android.ui.meal.MealEditorActivity::class.java)
                    .putExtra("kind",kind).putExtra("recipe_id",recipe.id).putExtra("recipe_name",recipe.name))
            }
        }
        action(getString(R.string.ui_00f9d79879),R.drawable.ic_clock_filled) {
            editLauncher.launch(android.content.Intent(this,CookingRecordActivity::class.java).putExtra("recipe_id",recipe.id))
        }
        if(recipe.canDelete) {
            action(getString(R.string.recipe_action_delete),R.drawable.ic_delete) {
                confirmDelete(recipe)
            }
        }
        sheet.setContentView(ui.scroll(this,content))
        sheet.show()
    }

    private fun confirmDelete(recipe: Recipe) {
        val id=recipe.id ?: return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(getString(R.string.recipe_delete_confirm,recipe.name))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.delete) { _, _ -> deleteRecipe(id) }
            .show()
    }

    private fun deleteRecipe(id: Long) {
        lifecycleScope.launch {
            try {
                Ui.ok(ApiClient.getService().deleteRecipe(id))
                val account=com.familyrecipes.android.data.local.LocalStore.account
                val records=com.familyrecipes.android.data.local.LocalStore.instance.records()
                runCatching { records.delete(account,"recipe_detail","$id:${ApiClient.contentLanguage()}") }
                runCatching { records.delete(account,"recipe_history",id.toString()) }
                setResult(RESULT_OK,android.content.Intent().putExtra("deleted_recipe_id",id))
                finish()
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { Ui.toast(this@RecipeDetailActivity,e) }
        }
    }

    private fun updateStartCookingLabel() {
        if (!::binding.isInitialized) return
        binding.btnStartCooking.text = getString(R.string.cooking_mode_start)
    }

    private fun setupToolbar() {
        // 简单设置返回按钮，不使用 ActionBar
        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
        binding.toolbar.title = UiStrings.s(com.familyrecipes.android.R.string.ui_fbb7e7ea47)
    }

    private fun loadRecipeDetail() {
        if (recipeId == 0L) {
            android.widget.Toast.makeText(this, UiStrings.s(com.familyrecipes.android.R.string.ui_a6b4953271), android.widget.Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        loadJob?.cancel()
        binding.progressBar.visibility = if(recipe==null) View.VISIBLE else View.GONE
        binding.detailError.visibility=View.GONE
        binding.btnRetry.setOnClickListener{loadRecipeDetail()}
        val requestContext=contextKey
        val account=com.familyrecipes.android.data.local.LocalStore.account
        val cacheKey="$recipeId:${ApiClient.contentLanguage()}"

        loadJob=lifecycleScope.launch {
            try {
                if(recipe==null) {
                    val cached=com.familyrecipes.android.data.local.LocalStore.instance.records().get(account,"recipe_detail",cacheKey)
                    runCatching{com.google.gson.Gson().fromJson(cached,Recipe::class.java)}.getOrNull()?.let {
                        recipe=it;loadedAccount=account;displayRecipe(it)
                    }
                }
                val response = ApiClient.getService().getRecipeDetail(recipeId)
                if(requestContext!=contextKey)return@launch
                if (response.isSuccessful && response.body()?.code == 200) {
                    recipe = response.body()?.data
                    recipe?.let { item ->
                        loadedContext=requestContext;loadedAccount=account;displayRecipe(item)
                        if(PreferenceManager.isLoggedIn()){val action=pendingAction;pendingAction=null;action?.invoke()}
                        try {
                            com.familyrecipes.android.data.local.RecipeHistory.record(account,item)
                            com.familyrecipes.android.data.local.LocalStore.instance.records().put(com.familyrecipes.android.data.local.LocalRecord(account,"recipe_detail",cacheKey,com.google.gson.Gson().toJson(item)))
                        } catch(e:CancellationException){throw e} catch(_:Exception){ /* Reading remains available if history cannot be saved. */ }
                    }
                } else {
                    if(response.code() in listOf(401,403,404)) {
                        recipe=null;binding.contentLayout.visibility=View.GONE
                        com.familyrecipes.android.data.local.LocalStore.instance.records().delete(account,"recipe_detail",cacheKey)
                    }
                    throw retrofit2.HttpException(response)
                }
            } catch(e:CancellationException){throw e
            } catch (e: Exception) {
                binding.detailError.visibility=View.VISIBLE
                binding.tvDetailError.text=Ui.errorMessage(this@RecipeDetailActivity,e)
            } finally {
                binding.progressBar.visibility = View.GONE
            }
        }
    }


    private fun loadStapleMatches(recipe: Recipe) {
        val ids=recipe.ingredients.orEmpty().mapNotNull{it.ingredientId}.filter{it>0L}.distinct()
        if(ids.isEmpty())return
        stapleMatchJob=lifecycleScope.launch{
            val matches=com.familyrecipes.android.util.StapleMatcher.load(ids)
            if(matches.isEmpty())return@launch
            stapleBadgeHosts.forEach{(id,hosts)->
                matches[id]?.firstOrNull()?.let{com.familyrecipes.android.util.StapleMatcher.attach(this@RecipeDetailActivity,hosts,it)}
            }
        }
    }

    private fun displayRecipe(recipe: Recipe) {
        binding.contentLayout.visibility = View.VISIBLE
        
        // 设置标题
        binding.toolbar.title = recipe.name
        binding.tvName.text = recipe.name
        
        // 显示编辑按钮（如果是当前用户创建的菜谱）
        val currentUserId = PreferenceManager.userId
        
        binding.btnEdit.visibility=if(currentUserId>0 && recipe.creatorId==currentUserId) View.VISIBLE else View.GONE
        binding.btnEdit.setOnClickListener{editLauncher.launch(android.content.Intent(this,EditRecipeActivity::class.java).putExtra("recipe_id",recipe.id))}
        // 设置封面图片
        if (!recipe.coverImage.isNullOrEmpty()) {
            Glide.with(this)
                .load(com.familyrecipes.android.util.MediaImages.model(recipe.coverImage))
                .signature(com.bumptech.glide.signature.ObjectKey(com.familyrecipes.android.data.local.PreferenceManager.userId))
                .placeholder(R.drawable.placeholder_recipe)
                .error(R.drawable.placeholder_recipe)
                .into(binding.ivCover)
            binding.ivCover.visibility = View.VISIBLE
        } else {
            binding.ivCover.visibility = View.GONE
        }
        
        // 设置创建者信息
        val creatorName=recipe.creator?.username?.takeIf{it.isNotBlank()}
        binding.tvCreator.visibility=if(creatorName==null) View.INVISIBLE else View.VISIBLE
        if(creatorName!=null)binding.tvCreator.text=UiStrings.f(com.familyrecipes.android.R.string.creator_value,creatorName)
        
        // 设置标签
        binding.chipGroup.removeAllViews()
        recipe.tags?.filter { it.tagValue.trim().removePrefix("#") !in listOf("", "待确认") }?.distinctBy { (it.displayValue ?: it.tagValue).trim().removePrefix("#").trim().lowercase(java.util.Locale.ROOT) }?.forEach { tag ->
            val chip = com.google.android.material.chip.Chip(this).apply {
                // 如果tagValue已经包含#，就不再添加；否则添加#
                val displayText = "#${UiStrings.domain((tag.displayValue ?: tag.tagValue).trim().removePrefix("#").trim())}"
                text = displayText
                isClickable = true
                isCheckable = false
                chipBackgroundColor=android.content.res.ColorStateList.valueOf(Ui.pale)
                setTextColor(Ui.ink)
                textSize=14f
                chipStrokeWidth=0f
                chipMinHeight=32.dp().toFloat()
                setEnsureMinTouchTargetSize(true)
                setOnClickListener {
                    // 点击tag跳转到搜索页面，搜索该tag（移除#前缀）
                    val searchTag = tag.tagValue.removePrefix("#")
                    searchByTag(searchTag)
                }
            }
            binding.chipGroup.addView(chip)
        }
        
        // 设置描述
        if (!recipe.description.isNullOrEmpty()) {
            binding.tvDescription.text = com.familyrecipes.android.util.RecipeDocument.render(com.familyrecipes.android.util.RecipeText.clean(recipe.description.orEmpty()))
            binding.tvDescription.visibility = View.VISIBLE
            binding.descriptionHeading.visibility=View.VISIBLE
            // 简介始终完整展示，不再折叠，也不显示“展开”按钮。
            binding.tvDescription.maxLines=Int.MAX_VALUE
            binding.tvDescription.ellipsize=null
        } else {
            binding.tvDescription.visibility = View.GONE
            binding.descriptionHeading.visibility=View.GONE
        }
        
        val startId = recipe.id ?: recipeId
        binding.btnStartCooking.visibility = if (!recipe.steps.isNullOrEmpty()) View.VISIBLE else View.GONE
        binding.btnStartCooking.setOnClickListener {
            startActivity(android.content.Intent(this, CookingModeActivity::class.java).putExtra("recipe_id", startId))
        }
        binding.gallery.removeAllViews()
        val ui=com.familyrecipes.android.ui.design.Ui
        val diaryEntry = Ui.entry(
            this,
            getString(R.string.cooking_records_entry),
            getString(R.string.cooking_records_entry_sub),
            R.drawable.ic_clock_filled
        ) {
            startActivity(android.content.Intent(this,CookingRecordsActivity::class.java)
                .putExtra("recipe_id",recipe.id ?: recipeId).putExtra("recipe_name",recipe.name))
        }.apply { visibility = View.GONE }
        binding.gallery.addView(diaryEntry)
        checkCookingDiary(diaryEntry)
        recipe.sourceRecipeName?.let{binding.gallery.addView(ui.text(this,UiStrings.f(com.familyrecipes.android.R.string.adapted_value, it),15f))}
        if(!recipe.ingredients.isNullOrEmpty()) binding.gallery.addView(ui.text(this,getString(R.string.review_recipe_ingredients),21f,true))
        stapleMatchJob?.cancel()
        stapleBadgeHosts.clear()
        recipe.ingredients.orEmpty().forEach{
            val row=ui.row(this).apply{setPadding(0,3.dp(),0,3.dp())}
            val name=it.ingredient?.name.orEmpty()
            val thumb=android.widget.ImageView(this).apply{
                setImageDrawable(com.familyrecipes.android.util.IngredientIcon.drawable(name,it.ingredient?.category.orEmpty()))
                setPadding(6.dp(),6.dp(),6.dp(),6.dp())
                background=android.graphics.drawable.GradientDrawable().apply{
                    cornerRadius=10.dp().toFloat();setColor(Ui.surfaceAlt);setStroke(1.dp(),Ui.outlineSoft)
                }
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(thumb,android.widget.LinearLayout.LayoutParams(36.dp(),36.dp()).apply{marginEnd=10.dp()})
            row.addView(ui.text(this,name,17f),android.widget.LinearLayout.LayoutParams(0,-2,1f))
            it.ingredientId?.takeIf{id->id>0}?.let{id->
                val host=android.widget.LinearLayout(this).apply{
                    orientation=android.widget.LinearLayout.HORIZONTAL
                    gravity=android.view.Gravity.CENTER_VERTICAL
                }
                row.addView(host,android.widget.LinearLayout.LayoutParams(-2,-2).apply{marginStart=6.dp()})
                stapleBadgeHosts.getOrPut(id){mutableListOf()}.add(host)
            }
            row.addView(ui.text(this,it.amount.orEmpty(),16f).apply{setTextColor(Ui.muted);maxWidth=(resources.displayMetrics.widthPixels*0.35f).toInt();setPadding(12.dp(),0,0,0)})
            binding.gallery.addView(row)
        }
        loadStapleMatches(recipe)
        if(!recipe.steps.isNullOrEmpty()) binding.gallery.addView(ui.text(this,getString(R.string.review_recipe_steps),21f,true))
        recipe.steps.orEmpty().forEach{step->
            binding.gallery.addView(ui.text(this,getString(R.string.review_recipe_step,step.stepNumber),15f,true).apply{setTextColor(Ui.blue);setPadding(0,16.dp(),0,6.dp())})
            binding.gallery.addView(ui.text(this,com.familyrecipes.android.util.RecipeText.clean(step.description),18f).apply{setLineSpacing(4.dp().toFloat(),1.08f)})
            step.image?.takeIf{it!=recipe.coverImage}?.let{addPhoto(it,null)}
        }
        val galleryUrls=com.familyrecipes.android.util.RecipeEditorRules.galleryUrls(recipe.coverImage,recipe.steps.orEmpty().map{it.image},recipe.images.orEmpty().map{it.url})
        if(galleryUrls.isNotEmpty())binding.gallery.addView(ui.text(this,getString(R.string.review_recipe_photos),21f,true))
        galleryUrls.forEach{url->addPhoto(url,recipe.images.orEmpty().firstOrNull{it.url==url}?.caption)}
        if(recipe.description.isNullOrBlank() && recipe.steps.isNullOrEmpty() && recipe.ingredients.isNullOrEmpty())binding.gallery.addView(ui.text(this,getString(R.string.review_recipe_empty),16f))
        binding.btnMore.setOnClickListener { showMoreActions(recipe) }
        // 做菜记录统一收进独立日历页，不再把详情堆在菜谱正文下面。
        // 设置统计信息
        binding.tvViewCount.text = getString(R.string.recipe_views_compact, recipe.viewCount ?: 0)
        binding.tvFavoriteCount.text = getString(R.string.recipe_favorite_count_compact, recipe.favoriteCount ?: 0)
        binding.tvLikeCount.text = getString(R.string.recipe_like_count_compact, recipe.likeCount ?: 0)
        
        // 设置烹饪时间和难度
        if (recipe.cookingTime != null) {
            binding.tvCookingTime.text = UiStrings.f(com.familyrecipes.android.R.string.minutes_value, recipe.cookingTime)
            binding.tvCookingTime.visibility = View.VISIBLE
        } else {
            binding.tvCookingTime.visibility = View.GONE
        }
        
        if (recipe.difficulty != null) {
            binding.tvDifficulty.text = difficultyLabel(recipe.difficulty)
            binding.tvDifficulty.visibility = View.VISIBLE
        } else {
            binding.tvDifficulty.visibility = View.GONE
        }
        
        // 设置份数
        if (recipe.servings != null) {
            binding.tvServings.text = UiStrings.f(com.familyrecipes.android.R.string.servings_value, recipe.servings)
            binding.tvServings.visibility = View.VISIBLE
        } else {
            binding.tvServings.visibility = View.GONE
        }
        
        // 设置外部链接
        if (!recipe.externalRecipes.isNullOrEmpty()) {
            binding.cardExternalLinks.visibility = View.VISIBLE
            val links = recipe.externalRecipes.toMutableList()
            val adapter = ExternalLinkDetailAdapter(
                links,
                canEdit = recipe.creatorId == PreferenceManager.userId,
                onCopyClick = { url ->
                    // 复制链接到剪贴板
                    copyToClipboard(url)
                },
                onOpenClick = { url ->
                    // 点击外部链接，在浏览器中打开
                    android.util.Log.d("RecipeDetail", "准备打开外部链接: $url")
                    openUrlInBrowser(url)
                },
                onNoteEdit = { index, link ->
                    editExternalLinkNote(recipe, links, index, link)
                }
            )
            externalLinkAdapter = adapter
            binding.recyclerExternalLinks.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
            binding.recyclerExternalLinks.adapter = adapter
        } else {
            binding.cardExternalLinks.visibility = View.GONE
        }

        // 设置外部饭店/外卖链接（后端仅对本人、好友、同群成员返回）
        if (!recipe.restaurantLinks.isNullOrEmpty()) {
            binding.cardRestaurantLinks.visibility = View.VISIBLE
            val rLinks = recipe.restaurantLinks.map {
                com.familyrecipes.android.data.model.ExternalRecipe(
                    id = it.id,
                    recipeId = it.recipeId,
                    title = it.title,
                    url = it.url,
                    source = it.source,
                    thumbnail = null,
                    addedBy = it.addedBy,
                    createdAt = it.createdAt,
                    notes = it.notes,
                    sortOrder = it.sortOrder
                )
            }.toMutableList()
            val rAdapter = ExternalLinkDetailAdapter(
                rLinks,
                canEdit = recipe.creatorId == PreferenceManager.userId,
                onCopyClick = { url -> copyToClipboard(url) },
                onOpenClick = { url -> openUrlInBrowser(url) },
                onNoteEdit = { index, link ->
                    editRestaurantLinkNote(recipe, rLinks, index, link)
                }
            )
            restaurantLinkAdapter = rAdapter
            binding.recyclerRestaurantLinks.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
            binding.recyclerRestaurantLinks.adapter = rAdapter
        } else {
            binding.cardRestaurantLinks.visibility = View.GONE
        }
        
        // 评论
        binding.btnSendComment.setOnClickListener { sendComment() }
        binding.etCommentInput.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                sendComment(); true
            } else false
        }
        loadComments()
        loadFamilyPreferences()

        // 喜欢（heart）和收藏（star）是两个独立动作。
        updateLikeButton(recipe.isLiked == true)
        binding.btnLike.setOnClickListener { toggleLike() }
        updateFavoriteButton(recipe.isFavorite == true)
        binding.btnFavorite.setOnClickListener { toggleFavorite() }
        
        // 设置差评按钮
        updateDislikeButton(recipe.isDisliked == true)
        binding.btnDislike.setOnClickListener {
            toggleDislike()
        }
        returnUpdatedRecipe()
    }

    private fun editExternalLinkNote(recipe: Recipe, links: MutableList<com.familyrecipes.android.data.model.ExternalRecipe>,
                                     index: Int, link: com.familyrecipes.android.data.model.ExternalRecipe) {
        val input = Ui.field(this, getString(R.string.link_notes), link.notes.orEmpty(), true).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
            minLines = 3
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.link_note_title)
            .setView(Ui.scroll(this, Ui.box(this, 8).apply { addView(input) }))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val note = input.text?.toString().orEmpty().trim()
                it.isEnabled = false
                lifecycleScope.launch {
                    try {
                        Ui.ok(ApiClient.getService().updateExternalLinkNote(
                            id = recipe.id!!, linkId = link.id!!, body = mapOf("note" to note)))
                        links[index] = link.copy(notes = note)
                        externalLinkAdapter?.notifyItemChanged(index)
                        dialog.dismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@RecipeDetailActivity, e)
                    } finally {
                        it.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun editRestaurantLinkNote(recipe: Recipe, links: MutableList<com.familyrecipes.android.data.model.ExternalRecipe>,
                                       index: Int, link: com.familyrecipes.android.data.model.ExternalRecipe) {
        val linkId = link.id ?: return
        val input = Ui.field(this, getString(R.string.restaurant_link_notes_hint), link.notes.orEmpty(), true).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
            minLines = 3
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.link_note_title)
            .setView(Ui.scroll(this, Ui.box(this, 8).apply { addView(input) }))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val note = input.text?.toString().orEmpty().trim()
                it.isEnabled = false
                lifecycleScope.launch {
                    try {
                        Ui.ok(ApiClient.getService().updateRestaurantLinkNote(
                            id = recipe.id!!, linkId = linkId, body = mapOf("note" to note)))
                        links[index] = link.copy(notes = note)
                        restaurantLinkAdapter?.notifyItemChanged(index)
                        this@RecipeDetailActivity.recipe = this@RecipeDetailActivity.recipe?.let { cur ->
                            cur.copy(restaurantLinks = cur.restaurantLinks?.map { rl ->
                                if (rl.id == linkId) rl.copy(notes = note) else rl
                            })
                        }
                        returnUpdatedRecipe()
                        dialog.dismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Ui.toast(this@RecipeDetailActivity, e)
                    } finally {
                        it.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun loadComments() {
        commentsJob?.cancel()
        commentsJob = lifecycleScope.launch {
            try {
                renderComments(Ui.data(ApiClient.getService().getComments(recipeId)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 评论加载失败不影响菜谱正文阅读
                if (::binding.isInitialized) {
                    binding.commentsList.removeAllViews()
                    binding.tvCommentsEmpty.visibility = View.GONE
                }
            }
        }
    }

    private fun loadFamilyPreferences() {
        familyPreferencesJob?.cancel()
        binding.cardFamilyPreferences.visibility = View.GONE
        binding.familyPreferencesList.removeAllViews()
        if (!PreferenceManager.isLoggedIn()) return
        familyPreferencesJob = lifecycleScope.launch {
            try {
                val kitchen = PreferenceManager.currentKitchenId
                val lovers = if (kitchen != null) {
                    runCatching {
                        Ui.data(ApiClient.getService().recipeLikeMembers(recipeId, kitchen))
                            .filter { it.liked }
                    }.getOrDefault(emptyList())
                } else emptyList()
                val rows = runCatching {
                    Ui.data(ApiClient.getService().recipePreferences(recipeId))
                }.getOrDefault(emptyList())
                if (!::binding.isInitialized || (rows.isEmpty() && lovers.isEmpty())) return@launch
                renderFamilyPreferences(rows, lovers)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 无共同家庭群或接口失败时不展示，菜谱正文不受影响。
                if (::binding.isInitialized) binding.cardFamilyPreferences.visibility = View.GONE
            }
        }
    }

    private fun renderFamilyPreferences(
        rows: List<com.familyrecipes.android.data.model.SharedRecipePreference>,
        lovers: List<com.familyrecipes.android.data.model.GroupLikeMember> = emptyList()
    ) {
        binding.familyPreferencesList.removeAllViews()
        if (lovers.isNotEmpty()) {
            val names = lovers.joinToString("、") { m ->
                if (m.id == PreferenceManager.userId) "${m.displayName}(${getString(R.string.recipe_preference_you)})"
                else m.displayName
            }
            val loverRow = Ui.row(this).apply {
                setPadding(10.dp(), 8.dp(), 10.dp(), 8.dp())
                background = with(Ui) { this@RecipeDetailActivity.paperCard(Ui.pale, 12, Ui.outlineSoft) }
            }
            loverRow.addView(
                Ui.text(this, getString(R.string.recipe_detail_family_lovers, names), 14f, true).apply {
                    setTextColor(Ui.primaryDark)
                    setPadding(0, 0, 6.dp(), 0)
                },
                android.widget.LinearLayout.LayoutParams(0, -2, 1f)
            )
            recipe?.let { cur ->
                loverRow.addView(
                    Ui.pillButton(this, getString(R.string.recipe_detail_edit_lovers)) {
                        editFamilyLikes(cur)
                    }
                )
            }
            binding.familyPreferencesList.addView(
                loverRow,
                android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                    if (rows.isNotEmpty()) bottomMargin = 8.dp()
                }
            )
        }
        rows.groupBy { it.userId }.forEach { (memberId, preferences) ->
            val block = Ui.box(this, 0).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setPadding(0, 6.dp(), 0, 8.dp())
            }
            val header = Ui.row(this)
            val name = preferences.firstOrNull()?.username.orEmpty()
            header.addView(
                com.familyrecipes.android.ui.design.UserAvatar.create(this, name, preferences.firstOrNull()?.avatar),
                android.widget.LinearLayout.LayoutParams(32.dp(), 32.dp()).apply { marginEnd = 8.dp() })
            header.addView(
                Ui.text(this, if (memberId == PreferenceManager.userId) "$name · ${getString(R.string.recipe_preference_you)}" else name, 15f, true).apply {
                    setPadding(0, 0, 0, 0)
                },
                android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            block.addView(header)
            preferences.forEach { preference ->
                val line = Ui.row(this).apply {
                    setPadding(40.dp(), 3.dp(), 0, 3.dp())
                    gravity = android.view.Gravity.TOP
                }
                line.addView(kindChip(preference.kind))
                val words = Ui.box(this, 0).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setPadding(8.dp(), 0, 0, 0)
                }
                val title = preference.ingredientName.ifBlank { getString(R.string.preference_custom) }
                words.addView(Ui.text(this, title, 14f, true).apply { setPadding(0, 0, 0, 0) })
                if (preference.note.isNotBlank()) {
                    words.addView(Ui.text(this, preference.note, 13f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 2.dp(), 0, 0)
                        setLineSpacing(2.dp().toFloat(), 1.05f)
                    })
                }
                if (preference.authorName.isNotBlank()) {
                    words.addView(Ui.text(this, getString(R.string.member_preferences_recorded_by, preference.authorName), 11f).apply {
                        setTextColor(Ui.muted)
                        setPadding(0, 2.dp(), 0, 0)
                    })
                }
                line.addView(words, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                block.addView(line)
            }
            binding.familyPreferencesList.addView(block)
        }
        binding.cardFamilyPreferences.visibility = View.VISIBLE
    }

    private fun kindChip(kind: String): android.widget.TextView {
        val like = kind == "LIKE"
        return android.widget.TextView(this).apply {
            text = getString(if (like) R.string.preference_like else R.string.preference_avoid)
            textSize = 11f
            setTextColor(if (like) Ui.primaryDark else getColor(R.color.error))
            gravity = android.view.Gravity.CENTER
            setPadding(7.dp(), 3.dp(), 7.dp(), 3.dp())
            background = with(Ui) { this@RecipeDetailActivity.paperPill(if (like) Ui.pale else Ui.warm) }
            minWidth = 42.dp()
        }
    }

    private fun renderComments(comments: List<com.familyrecipes.android.data.model.RecipeComment>) {
        binding.commentsList.removeAllViews()
        binding.tvCommentsEmpty.visibility = if (comments.isEmpty()) View.VISIBLE else View.GONE
        comments.forEach { comment ->
            val card = Ui.box(this, 0).apply { setPadding(0, 8.dp(), 0, 8.dp()) }
            val header = Ui.row(this)
            header.addView(
                com.familyrecipes.android.ui.design.UserAvatar.create(
                    this, comment.user?.username.orEmpty(), comment.user?.avatar),
                android.widget.LinearLayout.LayoutParams(32.dp(), 32.dp()).apply { marginEnd = 8.dp() })
            val names = Ui.box(this, 0).apply { setBackgroundColor(android.graphics.Color.TRANSPARENT) }
            names.addView(Ui.text(this, comment.user?.username ?: UiStrings.s(R.string.ui_1622dc9b6b), 15f, true).apply { setPadding(0, 0, 0, 0) })
            names.addView(Ui.text(this, formatCommentTime(comment.createdAt), 12f).apply { setTextColor(Ui.muted); setPadding(0, 0, 0, 0) })
            header.addView(names, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            val author = comment.user
            if (author?.id != null && author.id == PreferenceManager.userId) {
                header.addView(Ui.button(this, getString(R.string.recipe_comment_delete)) { deleteComment(comment) }.apply { textSize = 13f; minHeight = (36 * resources.displayMetrics.density).toInt() })
            } else if (author?.id != null) {
                header.isFocusable = true
                header.setOnClickListener {
                    startActivity(android.content.Intent(this, com.familyrecipes.android.ui.profile.UserProfileActivity::class.java)
                        .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USER_ID, author.id)
                        .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USERNAME, author.username)
                        .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_AVATAR, author.avatar))
                }
            }
            card.addView(header)
            card.addView(Ui.text(this, comment.content, 15f).apply { setPadding(0, 6.dp(), 0, 4.dp()); setLineSpacing(2.dp().toFloat(), 1.05f) })
            binding.commentsList.addView(card)
        }
    }

    private fun formatCommentTime(value: String?): String =
        value.orEmpty().replace('T', ' ').take(16)

    private fun sendComment() {
        val content = binding.etCommentInput.text.toString().trim()
        if (content.isEmpty()) return
        authenticated {
            binding.btnSendComment.isEnabled = false
            lifecycleScope.launch {
                try {
                    Ui.ok(ApiClient.getService().addComment(recipeId, mapOf("content" to content)))
                    binding.etCommentInput.setText("")
                    loadComments()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Ui.toast(this@RecipeDetailActivity, e)
                } finally {
                    binding.btnSendComment.isEnabled = true
                }
            }
        }
    }

    private fun deleteComment(comment: com.familyrecipes.android.data.model.RecipeComment) {
        val id = comment.id ?: return
        authenticated {
            lifecycleScope.launch {
                try {
                    Ui.ok(ApiClient.getService().deleteComment(recipeId, id))
                    loadComments()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Ui.toast(this@RecipeDetailActivity, e)
                }
            }
        }
    }

    private fun addPhoto(url:String,caption:String?) {
        val image=android.widget.ImageView(this).apply{adjustViewBounds=true;maxHeight=(resources.displayMetrics.heightPixels*0.55f).toInt();scaleType=android.widget.ImageView.ScaleType.FIT_CENTER;contentDescription=caption ?: getString(R.string.review_image_description)}
        binding.gallery.addView(image,android.widget.LinearLayout.LayoutParams(-1,-2).apply{topMargin=8.dp();bottomMargin=8.dp()})
        Glide.with(this).load(com.familyrecipes.android.util.MediaImages.model(url)).signature(com.bumptech.glide.signature.ObjectKey(PreferenceManager.userId)).into(image)
        if(!caption.isNullOrBlank())binding.gallery.addView(Ui.text(this,caption,14f).apply{setTextColor(Ui.muted)})
    }

    private fun updateLikeButton(isLiked: Boolean) {
        binding.btnLike.text = getString(if (isLiked) R.string.recipe_liked_short else R.string.recipe_like_short)
        binding.btnLike.setIconResource(if (isLiked) R.drawable.ic_heart_filled else R.drawable.ic_heart_border)
        binding.btnLike.strokeColor = getColorStateList(if (isLiked) R.color.error else R.color.gray)
    }

    private fun updateFavoriteButton(isFavorite: Boolean) {
        if (isFavorite) {
            binding.btnFavorite.text = UiStrings.s(com.familyrecipes.android.R.string.ui_934ebd87e6)
            binding.btnFavorite.setIconResource(R.drawable.ic_star_filled)
        } else {
            binding.btnFavorite.text = UiStrings.s(com.familyrecipes.android.R.string.ui_ae336cd047)
            binding.btnFavorite.setIconResource(R.drawable.ic_star_border)
        }
    }
    
    private fun updateDislikeButton(isDisliked: Boolean) {
        if (isDisliked) {
            binding.btnDislike.setIconResource(R.drawable.ic_thumb_down)
            binding.btnDislike.strokeColor = getColorStateList(R.color.error)
        } else {
            binding.btnDislike.setIconResource(R.drawable.ic_thumb_down_outline)
            binding.btnDislike.strokeColor = getColorStateList(R.color.gray)
        }
    }

    private fun toggleLike() = authenticated {
        if(!reactionBusy) {
            reactionBusy=true;binding.btnLike.isEnabled=false;binding.btnFavorite.isEnabled=false;binding.btnDislike.isEnabled=false
            lifecycleScope.launch {
                try {
                    val liked=Ui.data(ApiClient.getService().toggleLike(recipeId))
                    recipe=recipe?.let{it.copy(isLiked=liked,likeCount=((it.likeCount?:0)+if(liked)1 else -1).coerceAtLeast(0))}
                    updateLikeButton(liked)
                    binding.tvLikeCount.text=getString(R.string.recipe_like_count_compact,recipe?.likeCount?:0)
                    loadFamilyPreferences()
                    returnUpdatedRecipe()
                } catch(e:CancellationException){throw e} catch(e:Exception){Ui.toast(this@RecipeDetailActivity,e)}
                finally{reactionBusy=false;binding.btnLike.isEnabled=true;binding.btnFavorite.isEnabled=true;binding.btnDislike.isEnabled=true}
            }
        }
    }

    private fun toggleFavorite() = authenticated {
        if(!reactionBusy) {
            reactionBusy=true;binding.btnLike.isEnabled=false;binding.btnFavorite.isEnabled=false;binding.btnDislike.isEnabled=false
            lifecycleScope.launch {
                try {
                    val favorite=Ui.data(ApiClient.getService().toggleFavorite(recipeId))
                    recipe=recipe?.let{it.copy(isFavorite=favorite,favoriteCount=((it.favoriteCount?:0)+if(favorite)1 else -1).coerceAtLeast(0))}
                    updateFavoriteButton(favorite)
                    binding.tvFavoriteCount.text=getString(R.string.recipe_favorite_count_compact,recipe?.favoriteCount?:0)
                    returnUpdatedRecipe()
                } catch(e:CancellationException){throw e} catch(e:Exception){Ui.toast(this@RecipeDetailActivity,e)}
                finally{reactionBusy=false;binding.btnLike.isEnabled=true;binding.btnFavorite.isEnabled=true;binding.btnDislike.isEnabled=true}
            }
        }
    }

    private fun toggleDislike() = authenticated {
        if(!reactionBusy) {
            reactionBusy=true;binding.btnLike.isEnabled=false;binding.btnFavorite.isEnabled=false;binding.btnDislike.isEnabled=false
            lifecycleScope.launch {
                try {
                    val disliked=Ui.data(ApiClient.getService().toggleDislike(recipeId))
                    recipe=recipe?.let{it.copy(isDisliked=disliked,dislikeCount=((it.dislikeCount?:0)+if(disliked)1 else -1).coerceAtLeast(0))}
                    updateDislikeButton(disliked);returnUpdatedRecipe()
                } catch(e:CancellationException){throw e} catch(e:Exception){Ui.toast(this@RecipeDetailActivity,e)}
                finally{reactionBusy=false;binding.btnLike.isEnabled=true;binding.btnFavorite.isEnabled=true;binding.btnDislike.isEnabled=true}
            }
        }
    }

    /**
     * 通过tag搜索
     */
    private fun searchByTag(tagValue: String) {
        // 回到菜谱页并使用搜索框同样的搜索路径，保证结果与手动搜标签一致。
        val intent = android.content.Intent(this, com.familyrecipes.android.ui.MainActivity::class.java).apply {
            putExtra("navigate_to", "recipes")
            putExtra("search_keyword", "#$tagValue")
            addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }
    
    /**
     * 复制链接到剪贴板
     */
    private fun copyToClipboard(url: String) {
        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText(UiStrings.s(com.familyrecipes.android.R.string.ui_42ca66bafb), url)
        clipboard.setPrimaryClip(clip)
        
        android.util.Log.d("RecipeDetail", "已复制链接: $url")
        android.widget.Toast.makeText(this, UiStrings.s(com.familyrecipes.android.R.string.ui_deb26c26fb), android.widget.Toast.LENGTH_SHORT).show()
    }
    
    /**
     * 使用完整链接打开系统默认的应用或浏览器
     */
    private fun openUrlInBrowser(url: String) {
        try {
            val target = com.familyrecipes.android.util.ExternalLinkUrl.validate(url)
            // Let Android route the complete deep link to the user's preferred app/browser.
            // Never launch a package's home activity or reconstruct its query parameters.
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target))
                .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
            startActivity(intent)
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, UiStrings.s(R.string.ui_72c1c093e4), android.widget.Toast.LENGTH_LONG).show()
        }
    }

}

/**
 * 外部链接详情页适配器（只读）
 */
class ExternalLinkDetailAdapter(
    private val links: List<com.familyrecipes.android.data.model.ExternalRecipe>,
    private val canEdit: Boolean,
    private val onCopyClick: (String) -> Unit,
    private val onOpenClick: (String) -> Unit,
    private val onNoteEdit: (Int, com.familyrecipes.android.data.model.ExternalRecipe) -> Unit
) : androidx.recyclerview.widget.RecyclerView.Adapter<ExternalLinkDetailAdapter.LinkViewHolder>() {

    class LinkViewHolder(view: android.view.View) : androidx.recyclerview.widget.RecyclerView.ViewHolder(view) {
        val ivThumbnail: android.widget.ImageView = view.findViewById(com.familyrecipes.android.R.id.iv_thumbnail)
        val tvTitle: android.widget.TextView = view.findViewById(com.familyrecipes.android.R.id.tv_title)
        val tvNotes: android.widget.TextView = view.findViewById(com.familyrecipes.android.R.id.tv_link_notes)
        val tvNoteEdit: android.widget.TextView = view.findViewById(com.familyrecipes.android.R.id.tv_note_edit)
        val btnCopy: android.widget.ImageView = view.findViewById(com.familyrecipes.android.R.id.btn_copy)
        val btnOpen: android.widget.ImageView = view.findViewById(com.familyrecipes.android.R.id.btn_open)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): LinkViewHolder {
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(com.familyrecipes.android.R.layout.item_external_link_detail, parent, false)
        return LinkViewHolder(view)
    }

    override fun onBindViewHolder(holder: LinkViewHolder, position: Int) {
        val link = links[position]
        
        val platform=com.familyrecipes.android.util.LinkPlatform.fromUrl(link.url)
        holder.tvTitle.text = link.title.ifBlank { link.url }
        holder.ivThumbnail.setImageDrawable(com.familyrecipes.android.ui.design.PlatformBadge(platform))
        holder.ivThumbnail.contentDescription=platform.label
        holder.tvNotes.text=link.notes.orEmpty()
        holder.tvNotes.visibility=if(link.notes.isNullOrBlank()) android.view.View.GONE else android.view.View.VISIBLE
        holder.tvNoteEdit.visibility = if (canEdit) android.view.View.VISIBLE else android.view.View.GONE
        holder.tvNoteEdit.text = holder.itemView.context.getString(
            if (link.notes.isNullOrBlank()) R.string.link_note_add else R.string.link_note_edit)
        holder.tvNoteEdit.setOnClickListener { onNoteEdit(position, link) }

        holder.itemView.setOnClickListener { onOpenClick(link.url) }
        holder.tvTitle.setOnClickListener { onOpenClick(link.url) }

        // 复制按钮
        holder.btnCopy.setOnClickListener {
            onCopyClick(link.url)
        }
        
        // 打开按钮
        holder.btnOpen.setOnClickListener {
            onOpenClick(link.url)
        }
    }

    override fun getItemCount(): Int = links.size
}

