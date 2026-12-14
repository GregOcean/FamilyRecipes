package com.familyrecipes.android.ui.recipe

import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.UiStrings
import androidx.core.widget.doAfterTextChanged
import com.familyrecipes.android.data.local.*
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.ActivityEditRecipeBinding
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileOutputStream

/**
 * 添加/编辑菜谱页面
 */
class EditRecipeActivity : AppCompatActivity() {

    private lateinit var ingredientField:EditText
    private lateinit var timeField:EditText
    private lateinit var tasteField:EditText
    private lateinit var cuisineField:EditText
    private lateinit var stepBox:android.widget.LinearLayout
    private val stepDrafts=mutableListOf<StepDraft>()
    private data class StepDraft(var text:String="",var image:String?=null,var duration:Int?=null)
    private var pendingStep:Int?=null
    private var aiBannerBtn: com.google.android.material.button.MaterialButton? = null
    private lateinit var similarBox: android.widget.LinearLayout
    private lateinit var adaptBannerView: TextView
    private var similarLookupJob: kotlinx.coroutines.Job? = null
    private var dismissedSimilarQuery: String = ""
    private var preservedCustomTitleOnAdapt: String? = null
    private fun setupStructuredEditor() {
        val parent=binding.etRecipeContent.parent.parent.parent as android.widget.LinearLayout
        val aiBtn = Ui.tonalButton(this, getString(R.string.ai_recipe_entry_btn)) {
            showAiParseDialog()
        }.apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = (12 * resources.displayMetrics.density).toInt()
            }
        }
        aiBannerBtn = aiBtn
        parent.addView(aiBtn, 0)

        val d = resources.displayMetrics.density
        adaptBannerView = Ui.text(this, "", 12.5f, true).apply {
            visibility = View.GONE
            setTextColor(Ui.primaryDark)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.pale)
                cornerRadius = 12f * d
                setStroke((1 * d).toInt(), Ui.outlineSoft)
            }
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = (8 * d).toInt()
            }
        }
        similarBox = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.surface)
                cornerRadius = 16f * d
                setStroke((1 * d).toInt(), Ui.blue)
            }
            layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = (8 * d).toInt()
            }
        }
        val titleIdx = parent.indexOfChild(binding.tilRecipeTitle)
        parent.addView(adaptBannerView, titleIdx + 1)
        parent.addView(similarBox, titleIdx + 2)
        val box=com.familyrecipes.android.ui.design.Ui.box(this,0)
        box.addView(com.familyrecipes.android.ui.design.Ui.text(this,UiStrings.s(com.familyrecipes.android.R.string.ui_c45c4747bb),18f,true))
        ingredientField=com.familyrecipes.android.ui.design.Ui.field(this,UiStrings.s(com.familyrecipes.android.R.string.ui_93b21972a4),multi=true);box.addView(ingredientField)
        fun fieldLabel(value:String)=com.familyrecipes.android.ui.design.Ui.text(this,value,12.5f).apply{setTextColor(com.familyrecipes.android.ui.design.Ui.muted)}
        box.addView(fieldLabel(UiStrings.s(com.familyrecipes.android.R.string.ui_1c0e1e271a)))
        timeField=com.familyrecipes.android.ui.design.Ui.field(this,"");timeField.inputType=android.text.InputType.TYPE_CLASS_NUMBER;box.addView(timeField)
        box.addView(fieldLabel(getString(R.string.review_taste_hint)))
        tasteField=Ui.field(this,"");box.addView(tasteField)
        box.addView(fieldLabel(getString(R.string.review_cuisine_hint)))
        cuisineField=Ui.field(this,"");box.addView(cuisineField)
        box.addView(com.familyrecipes.android.ui.design.Ui.text(this,UiStrings.s(com.familyrecipes.android.R.string.ui_fea10d57e2),18f,true));stepBox=com.familyrecipes.android.ui.design.Ui.box(this,0);box.addView(stepBox)
        box.addView(com.familyrecipes.android.ui.design.Ui.button(this,UiStrings.s(com.familyrecipes.android.R.string.ui_dd24a90cd5)){stepDrafts.add(StepDraft());drawSteps();saveDraft()})
        parent.addView(box,parent.indexOfChild(binding.etRecipeContent.parent.parent as View)+1)
        listOf(ingredientField,timeField,tasteField,cuisineField).forEach{it.doAfterTextChanged{saveDraft()}}
    }
    private fun drawSteps(){
        stepBox.removeAllViews()
        stepDrafts.forEachIndexed{index,step->
            val box=com.familyrecipes.android.ui.design.Ui.card(this)
            val stepTitle = buildString {
                append(UiStrings.f(com.familyrecipes.android.R.string.step_number, index + 1))
                step.duration?.takeIf { it > 0 }?.let {
                    append(" · ")
                    append(UiStrings.f(com.familyrecipes.android.R.string.minutes_value, it))
                }
            }
            box.addView(com.familyrecipes.android.ui.design.Ui.text(this,stepTitle,16f,true))
            val field=com.familyrecipes.android.ui.design.Ui.field(this,UiStrings.s(com.familyrecipes.android.R.string.ui_6b939b6382),step.text,true);box.addView(field);field.doAfterTextChanged{step.text=it.toString();saveDraft()}
            step.image?.let{url->
                val preview=ImageView(this).apply{adjustViewBounds=true;contentDescription=getString(R.string.review_image_description)}
                box.addView(preview,android.widget.LinearLayout.LayoutParams(-1,(160*resources.displayMetrics.density).toInt()))
                com.bumptech.glide.Glide.with(this).load(com.familyrecipes.android.util.MediaImages.model(url)).into(preview)
                box.addView(Ui.button(this,getString(R.string.review_step_remove_photo)){step.image=null;removeUnusedStepPhoto(url);drawSteps();saveDraft()})
            }
            box.addView(com.familyrecipes.android.ui.design.Ui.button(this,if(step.image==null)UiStrings.s(com.familyrecipes.android.R.string.ui_69f5326297) else UiStrings.s(com.familyrecipes.android.R.string.ui_0e8168f0dd)){pendingStep=index;pickImageLauncher.launch("image/*")})
            val gap = (6 * resources.displayMetrics.density).toInt()
            val actions=com.familyrecipes.android.ui.design.Ui.row(this)
            actions.addView(com.familyrecipes.android.ui.design.Ui.button(this,UiStrings.s(com.familyrecipes.android.R.string.ui_315eacd193)){if(index>0){java.util.Collections.swap(stepDrafts,index,index-1);drawSteps();saveDraft()}}.apply{isEnabled=index>0},android.widget.LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=gap/2})
            actions.addView(com.familyrecipes.android.ui.design.Ui.button(this,UiStrings.s(com.familyrecipes.android.R.string.ui_407fd4f2fb)){val removed=stepDrafts.removeAt(index);removed.image?.let(::removeUnusedStepPhoto);drawSteps();saveDraft()},android.widget.LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=gap/2})
            box.addView(actions);stepBox.addView(box)
        }
    }
    private suspend fun prepareIngredients():List<RecipeIngredient> =
        com.familyrecipes.android.util.IngredientEntryResolver.resolveRecipeLines(ingredientField.text.toString(),existingRecipe?.ingredients.orEmpty())
    private fun preparedSteps()=stepDrafts.mapIndexed{index,s->CookingStep(null,null,index+1,s.text,s.image,s.duration)}
    private fun cuisineTags()=com.familyrecipes.android.util.RecipeEditorRules.labels(cuisineField.text.toString()).map{RecipeTag(null,null,"cuisine",it)}
    private fun tasteTags()=com.familyrecipes.android.util.RecipeEditorRules.labels(tasteField.text.toString()).map{RecipeTag(null,null,"taste",it)}

    private lateinit var binding: ActivityEditRecipeBinding
    private val selectedImages = mutableListOf<Uri>()
    private val externalLinks = mutableListOf<ParsedExternalLink>()  // 外部做法链接
    private val restaurantLinks = mutableListOf<ParsedExternalLink>()  // 外部饭店/外卖链接（仅好友与群成员可见）
    private lateinit var imageAdapter: ImageGridAdapter
    private lateinit var linkAdapter: ExternalLinkAdapter
    private lateinit var restaurantLinkAdapter: ExternalLinkAdapter

    private val account = LocalStore.account
    private val kitchenId = PreferenceManager.currentKitchenId
    private var saved = false
    private var draftReady = false
    private var hasDraft = false
    private val photoMeta = mutableMapOf<String, RecipeImage>()
    private data class EditorDraft(val title: String, val content: String, val tags: String,
        val images: List<String>, val metadata: Map<String, RecipeImage>, val links: List<ParsedExternalLink>,
        val visibility: String, val groups: List<Long>, val original: Recipe?, val ingredientText:String?=null,val timeText:String?=null,val tasteText:String?=null,val stepData:List<StepDraft>?=null,val cuisineText:String?=null,val adaptSourceId:Long?=null,
        val restaurantLinks: List<ParsedExternalLink>? = null,
        val targetKitchenId: Long? = null,
        val targetOwnerGroupId: Long? = null)
    private var adaptSourceId:Long?=null
    private lateinit var draftKey:String
    private var recipeId: Long? = null  // 如果是编辑模式，这里保存菜谱ID
    private var existingRecipe: Recipe? = null  // 保存现有菜谱数据

    // 权限相关（新建菜谱默认归属当前所选厨房/群组，无需附图即可让当前群厨房成员看见）
    private var selectedVisibility: String = "group" // group, public, private
    private val selectedGroupIds = mutableListOf<Long>() // 分享的群组ID列表
    private var targetKitchenId: Long? = PreferenceManager.currentKitchenId
    private var targetOwnerGroupId: Long? = PreferenceManager.currentGroupId
    private var kitchenNameById: Map<Long, String> = emptyMap()
    private var groupNameById: Map<Long, String> = emptyMap()

    /**
     * 解析后的外部链接数据
     */
    data class ParsedExternalLink(
        val title: String,
        val url: String,
        val source: String,
        val thumbnail: String?,
        val notes: String? = null
    )

    // 选择图片的启动器
    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        val targetStep=pendingStep
        pendingStep=null
        if (uris.isNotEmpty()) lifecycleScope.launch {
            try {
                while(!draftReady)kotlinx.coroutines.delay(25)
                if(selectedImages.size>=30){android.widget.Toast.makeText(this@EditRecipeActivity,R.string.review_photo_limit,android.widget.Toast.LENGTH_SHORT).show();return@launch}
                for(uri in uris.take(if(targetStep!=null)1 else (30-selectedImages.size).coerceAtLeast(0))) {
                    val local=Uri.fromFile(com.familyrecipes.android.util.InventoryImages.copy(this@EditRecipeActivity,uri))
                    selectedImages.add(local)
                    photoMeta[local.toString()]=RecipeImage(local.toString(),if(targetStep!=null)"step" else "screenshot")
                    targetStep?.let{index->stepDrafts.getOrNull(index)?.let{step->val old=step.image;step.image=local.toString();old?.let(::removeUnusedStepPhoto)}}
                    saveDraft()
                }
                pendingStep=null;drawSteps()
                imageAdapter.notifyDataSetChanged()
            } catch(e: kotlinx.coroutines.CancellationException) { throw e }
              catch(_: Exception) { android.widget.Toast.makeText(this@EditRecipeActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_7b3a4d421f),android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityEditRecipeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val titleHint = android.text.SpannableString(getString(R.string.ui_76eb8e6731) + " *")
        titleHint.setSpan(
            android.text.style.ForegroundColorSpan(0xFFD32F2F.toInt()),
            titleHint.length - 1,
            titleHint.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.tilRecipeTitle.hint = titleHint

        // 检查是否是编辑模式
        recipeId = intent.getLongExtra("recipe_id", -1L).takeIf { it > 0 }

        adaptSourceId=intent.getLongExtra("adapt_source_id",-1).takeIf{it>0}
        draftKey=intent.getStringExtra("draft_key") ?: savedInstanceState?.getString("draft_key")
            ?: "recipe:${recipeId ?: java.util.UUID.randomUUID()}:${kitchenId ?: "none"}"
        pendingStep=savedInstanceState?.getInt("pending_step",-1)?.takeIf{it>=0}
        setupStructuredEditor()
        setupToolbar()
        setupImageGrid()
        setupExternalLinks()
        setupRestaurantLinks()
        setupPermission()
        setupPublishButton()

        listOf(binding.etRecipeTitle,binding.etRecipeContent,binding.etTags).forEach { field ->
            field.doAfterTextChanged { saveDraft() }
        }
        binding.etRecipeTitle.doAfterTextChanged { editable ->
            scheduleSimilarRecipeLookup(editable?.toString().orEmpty())
        }
        (binding.etRecipeContent.parent.parent as com.google.android.material.textfield.TextInputLayout).hint = UiStrings.s(com.familyrecipes.android.R.string.ui_87531402ee)
        binding.etRecipeContent.hint=null
        binding.btnPublish.text=if(recipeId==null)UiStrings.s(com.familyrecipes.android.R.string.ui_65a5713f64) else UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c)
        setEditingEnabled(false)
        lifecycleScope.launch {
            DraftWrites.flush()
            val stored=LocalStore.instance.records().get(account,"draft",draftKey)
            if(stored!=null) {
                hasDraft=true
                try { restoreDraft(com.google.gson.Gson().fromJson(stored,EditorDraft::class.java)) }
                catch(_: Exception) { android.widget.Toast.makeText(this@EditRecipeActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_674593ff88),android.widget.Toast.LENGTH_SHORT).show() }
                draftReady=true
                setEditingEnabled(true)
            } else if(recipeId!=null || adaptSourceId!=null) {
                binding.btnPublish.isEnabled=false
                binding.etRecipeTitle.isEnabled=false;binding.etRecipeContent.isEnabled=false;binding.etTags.isEnabled=false
                loadExistingRecipe(recipeId ?: adaptSourceId!!)
            } else { draftReady=true;setEditingEnabled(true) }
            refreshAdaptBanner()
            if (draftReady && recipeId == null && adaptSourceId == null) {
                scheduleSimilarRecipeLookup(binding.etRecipeTitle.text?.toString().orEmpty())
            }
            if (savedInstanceState == null && intent.getBooleanExtra("open_ai_parse", false)) {
                intent.removeExtra("open_ai_parse")
                showAiParseDialog()
            }
        }
        if(recipeId!=null) { binding.toolbar.title=UiStrings.s(com.familyrecipes.android.R.string.ui_55a6506c29);binding.btnPublish.text=UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c) }
    }

    private fun showAiParseDialog() {
        val box = Ui.box(this, 16)
        val input = Ui.field(this, getString(R.string.ai_recipe_sheet_hint), "", true).apply {
            minLines = 6
            maxLines = 12
            filters = arrayOf(android.text.InputFilter.LengthFilter(15000))
        }
        val statusText = Ui.text(this, "", 13f).apply {
            setTextColor(Ui.primaryDark)
            visibility = View.GONE
        }
        box.addView(input)
        box.addView(statusText)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.ai_recipe_sheet_title)
            .setView(Ui.scroll(this, box))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ai_recipe_parse_btn, null)
            .create()
        dialog.setOnShowListener {
            input.requestFocus()
            val posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            posBtn.setOnClickListener {
                val raw = input.text?.toString().orEmpty().trim()
                if (raw.isEmpty()) {
                    input.error = getString(R.string.ai_recipe_sheet_hint)
                    return@setOnClickListener
                }
                posBtn.isEnabled = false
                negBtn.isEnabled = false
                input.isEnabled = false
                statusText.text = getString(R.string.ai_recipe_parsing)
                statusText.visibility = View.VISIBLE
                lifecycleScope.launch {
                    try {
                        val draft = Ui.data(ApiClient.getService().aiParseRecipe(AiParseRecipeRequest(raw)))
                        applyAiParsedDraft(draft)
                        dialog.dismiss()
                        val tokens = draft.usage?.totalTokens ?: 0
                        android.widget.Toast.makeText(
                            this@EditRecipeActivity,
                            getString(R.string.ai_recipe_done_toast, tokens),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        statusText.text = Ui.errorMessage(this@EditRecipeActivity, e)
                        posBtn.isEnabled = true
                        negBtn.isEnabled = true
                        input.isEnabled = true
                    }
                }
            }
        }
        dialog.show()
    }

    private fun applyAiParsedDraft(parsed: AiParsedRecipeDraft) {
        if (parsed.name.isNotBlank()) binding.etRecipeTitle.setText(parsed.name.trim())
        if (!parsed.notes.isNullOrBlank()) binding.etRecipeContent.setText(parsed.notes.trim())
        if (parsed.cookingTime != null && parsed.cookingTime > 0) {
            timeField.setText(parsed.cookingTime.toString())
        }
        if (parsed.ingredients.isNotEmpty()) {
            val lines = parsed.ingredients.filter { it.name.isNotBlank() }.joinToString("\n") { ing ->
                val amt = ing.amount?.trim().orEmpty()
                if (amt.isEmpty()) ing.name.trim() else "${ing.name.trim()} | $amt"
            }
            if (lines.isNotBlank()) ingredientField.setText(lines)
        }
        if (parsed.steps.isNotEmpty()) {
            val newSteps = parsed.steps.filter { it.description.isNotBlank() }
                .map { StepDraft(it.description.trim(), null, it.duration?.takeIf { d -> d > 0 }) }
            if (newSteps.isNotEmpty()) {
                stepDrafts.clear()
                stepDrafts.addAll(newSteps)
                drawSteps()
            }
        }
        parsed.tags["taste"]?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let {
            tasteField.setText(it.joinToString("、"))
        }
        parsed.tags["cuisine"]?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let {
            cuisineField.setText(it.joinToString("、"))
        }
        val otherTags = parsed.tags
            .filterKeys { it != "taste" && it != "cuisine" }
            .values.flatten()
            .map { it.trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (otherTags.isNotEmpty()) {
            binding.etTags.setText(otherTags.joinToString(" ") { "#$it" })
        }
        parsed.externalRecipes.forEach { l ->
            val clean = runCatching { com.familyrecipes.android.util.ExternalLinkUrl.validate(l.url) }.getOrNull()
            if (clean != null && externalLinks.none { it.url == clean } && externalLinks.size < 30) {
                val platform = com.familyrecipes.android.util.LinkPlatform.fromUrl(clean)
                externalLinks.add(ParsedExternalLink(
                    title = l.title?.takeIf { it.isNotBlank() } ?: parsed.name.ifBlank { platform.label },
                    url = clean,
                    source = platform.label,
                    thumbnail = null,
                    notes = l.notes
                ))
            }
        }
        linkAdapter.notifyDataSetChanged()

        parsed.restaurantLinks.forEach { l ->
            val clean = runCatching { com.familyrecipes.android.util.ExternalLinkUrl.validate(l.url) }.getOrNull()
            if (clean != null && restaurantLinks.none { it.url == clean } && restaurantLinks.size < 30) {
                val platform = com.familyrecipes.android.util.LinkPlatform.fromUrl(clean)
                restaurantLinks.add(ParsedExternalLink(
                    title = l.title?.takeIf { it.isNotBlank() } ?: parsed.name.ifBlank { platform.label },
                    url = clean,
                    source = platform.label,
                    thumbnail = null,
                    notes = l.notes
                ))
            }
        }
        restaurantLinkAdapter.notifyDataSetChanged()
        if (!hasAnyImage() && selectedVisibility == "public") {
            selectedVisibility = "group"
            updatePermissionDisplay()
        }
        saveDraft()
    }
    private fun setEditingEnabled(enabled:Boolean) {
        binding.etRecipeTitle.isEnabled=enabled;binding.etRecipeContent.isEnabled=enabled;binding.etTags.isEnabled=enabled
        binding.btnPublish.isEnabled=enabled;binding.btnAddExternalLink.isEnabled=enabled;binding.btnAddRestaurantLink.isEnabled=enabled;binding.layoutPermission.isEnabled=enabled
        fun enableTree(view:View) {
            view.isEnabled=enabled
            if(view is android.view.ViewGroup) for(i in 0 until view.childCount) enableTree(view.getChildAt(i))
        }
        enableTree(binding.root)
        enableTree(stepBox);ingredientField.isEnabled=enabled;timeField.isEnabled=enabled;tasteField.isEnabled=enabled;cuisineField.isEnabled=enabled
        enableTree(binding.recyclerImages)
        enableTree(binding.recyclerExternalLinks)
        enableTree(binding.recyclerRestaurantLinks)
    }
    private fun saveDraft() {
        if(!draftReady || saved) return
        if(!hasDraft && recipeId==null && binding.etRecipeTitle.text.isNullOrBlank() && binding.etRecipeContent.text.isNullOrBlank() && selectedImages.isEmpty() && externalLinks.isEmpty() && restaurantLinks.isEmpty() && ingredientField.text.isBlank() && stepDrafts.isEmpty() && timeField.text.isBlank() && tasteField.text.isBlank() && cuisineField.text.isBlank())return
        hasDraft=true
        val draft=EditorDraft(binding.etRecipeTitle.text.toString(),binding.etRecipeContent.text.toString(),
            binding.etTags.text.toString(),selectedImages.map { it.toString() },photoMeta.toMap(),externalLinks.toList(),
            selectedVisibility,selectedGroupIds.toList(),existingRecipe,ingredientField.text.toString(),timeField.text.toString(),tasteField.text.toString(),stepDrafts.toList(),cuisineField.text.toString(),adaptSourceId,
            restaurantLinks.toList(), targetKitchenId, targetOwnerGroupId)
        DraftWrites.put(account,draftKey,com.google.gson.Gson().toJson(draft))
    }
    private fun restoreDraft(draft: EditorDraft) {
        binding.etRecipeTitle.setText(draft.title);binding.etRecipeContent.setText(draft.content);binding.etTags.setText(draft.tags)
        ingredientField.setText(draft.ingredientText);timeField.setText(draft.timeText);tasteField.setText(draft.tasteText);stepDrafts.clear();stepDrafts.addAll(draft.stepData.orEmpty());drawSteps()
        selectedImages.clear();selectedImages.addAll(draft.images.map(Uri::parse))
        photoMeta.clear();photoMeta.putAll(draft.metadata)
        externalLinks.clear();externalLinks.addAll(draft.links)
        restaurantLinks.clear();restaurantLinks.addAll(draft.restaurantLinks.orEmpty())
        selectedVisibility=draft.visibility;selectedGroupIds.clear();selectedGroupIds.addAll(draft.groups)
        targetKitchenId = draft.targetKitchenId ?: draft.original?.kitchenId ?: PreferenceManager.currentKitchenId
        targetOwnerGroupId = draft.targetOwnerGroupId ?: draft.original?.ownerGroupId ?: PreferenceManager.currentGroupId
        adaptSourceId=draft.adaptSourceId;cuisineField.setText(draft.cuisineText)
        existingRecipe=draft.original;imageAdapter.notifyDataSetChanged();linkAdapter.notifyDataSetChanged();restaurantLinkAdapter.notifyDataSetChanged();updatePermissionDisplay()
    }
    override fun onStop() { saveDraft();super.onStop() }
    override fun onSaveInstanceState(out:Bundle) {
        out.putString("draft_key",draftKey);out.putInt("pending_step",pendingStep ?: -1)
        saveDraft();super.onSaveInstanceState(out)
    }
    private fun removeUnusedStepPhoto(url:String) {
        if(stepDrafts.none{it.image==url} && photoMeta[url]?.category=="step") {
            selectedImages.removeAll{it.toString()==url};photoMeta.remove(url)
            if(::imageAdapter.isInitialized)imageAdapter.notifyDataSetChanged()
        }
    }
    private fun removePhoto(index:Int) {
        if(index !in selectedImages.indices)return
        val url=selectedImages.removeAt(index).toString();photoMeta.remove(url)
        stepDrafts.forEach{if(it.image==url)it.image=null}
        drawSteps();imageAdapter.notifyDataSetChanged();saveDraft()
    }
    private fun editImageMetadata(index: Int) {
        val key=selectedImages[index].toString()
        val current=photoMeta[key] ?: RecipeImage(key)
        val categories=arrayOf("cover","step","screenshot","cooking_record","other")
        val labels=arrayOf(UiStrings.s(com.familyrecipes.android.R.string.ui_412310615b),UiStrings.s(com.familyrecipes.android.R.string.ui_0d5635dea1),UiStrings.s(com.familyrecipes.android.R.string.ui_a334f6e2d9),UiStrings.s(com.familyrecipes.android.R.string.ui_b107c6ae6b),getString(R.string.review_other_photo))
        val box=android.widget.LinearLayout(this).apply { orientation=android.widget.LinearLayout.VERTICAL }
        val caption=EditText(this).apply { hint=UiStrings.s(com.familyrecipes.android.R.string.ui_cea52e2a12);setText(current.caption) }
        var category=current.category.takeIf{it in categories} ?: categories.first()
        val spinner=Ui.select(this,labels.toList(),categories.indexOf(category).coerceAtLeast(0)){category=categories[it]}
        box.addView(spinner);box.addView(caption)
        AlertDialog.Builder(this).setTitle(UiStrings.s(com.familyrecipes.android.R.string.ui_04eefad0c1)).setView(box).setPositiveButton(UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c)) { _,_ ->
            photoMeta[key]=current.copy(category=category,caption=caption.text.toString())
            saveDraft()
        }.setNegativeButton(UiStrings.s(com.familyrecipes.android.R.string.ui_625fb26b4b),null).show()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
        binding.toolbar.menu.add(R.string.review_discard_draft).setOnMenuItemClickListener {
            AlertDialog.Builder(this).setMessage(R.string.review_discard_draft_message)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.review_discard_draft){_,_->
                    lifecycleScope.launch {try {DraftWrites.clear(account,draftKey);saved=true;finish()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){Ui.toast(this@EditRecipeActivity,e)}}
                }.show();true
        }
    }

    private fun setupImageGrid() {
        imageAdapter = ImageGridAdapter(selectedImages, { if(draftReady && binding.btnPublish.isEnabled) removePhoto(it) }, { if(draftReady && binding.btnPublish.isEnabled) editImageMetadata(it) }) {
            if(draftReady && binding.btnPublish.isEnabled) pickImageLauncher.launch("image/*")
        }

        binding.recyclerImages.apply {
            layoutManager = GridLayoutManager(this@EditRecipeActivity, 3)
            adapter = imageAdapter
        }
    }

    private fun setupExternalLinks() {
        linkAdapter = ExternalLinkAdapter(externalLinks, { position ->
            externalLinks.removeAt(position);saveDraft();linkAdapter.notifyDataSetChanged()
        }, { position -> editExternalLink(position) }, { position, delta ->
            val target=position+delta
            if(target in externalLinks.indices) {
                java.util.Collections.swap(externalLinks,position,target)
                saveDraft();linkAdapter.notifyDataSetChanged()
            }
        })

        binding.recyclerExternalLinks.apply {
            layoutManager = LinearLayoutManager(this@EditRecipeActivity)
            adapter = linkAdapter
        }

        // 添加外部链接按钮
        binding.btnAddExternalLink.setOnClickListener {
            showAddLinkDialog()
        }
    }

    private fun setupRestaurantLinks() {
        restaurantLinkAdapter = ExternalLinkAdapter(restaurantLinks, { position ->
            restaurantLinks.removeAt(position); saveDraft(); restaurantLinkAdapter.notifyDataSetChanged()
        }, { position -> editRestaurantLink(position) }, { position, delta ->
            val target = position + delta
            if (target in restaurantLinks.indices) {
                java.util.Collections.swap(restaurantLinks, position, target)
                saveDraft(); restaurantLinkAdapter.notifyDataSetChanged()
            }
        })

        binding.recyclerRestaurantLinks.apply {
            layoutManager = LinearLayoutManager(this@EditRecipeActivity)
            adapter = restaurantLinkAdapter
        }

        binding.btnAddRestaurantLink.setOnClickListener {
            showAddRestaurantLinkDialog()
        }
    }

    private fun extractHttpUrlAndTitle(raw: String): Pair<String?, String> {
        val text = raw.trim()
        val match = Regex("https?://[^\\s<>\"，。！？；（）]+").find(text) ?: return null to ""
        val rawUrl = match.value.trimEnd('.', ',', '!', ';', ':', '）', ')')
        val cleanUrl = runCatching {
            val validated = com.familyrecipes.android.util.ExternalLinkUrl.validate(rawUrl)
            if (validated.length <= 1000 && java.net.URI(validated).userInfo == null) validated else null
        }.getOrNull() ?: return null to ""
        val remainder = (text.substring(0, match.range.first) + " " + text.substring(match.range.last + 1))
            .replace(Regex("复制后打开.*"), "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleanUrl to remainder.take(200)
    }

    private fun defaultRestaurantLinkTitle(url: String, extracted: String): String {
        if (extracted.isNotBlank()) return extracted.take(200)
        val platform = com.familyrecipes.android.util.LinkPlatform.fromUrl(url)
        val hostLabel = if (platform != com.familyrecipes.android.util.LinkPlatform.WEB) platform.label
            else runCatching { java.net.URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
        val dish = binding.etRecipeTitle.text?.toString().orEmpty().trim()
        val combined = listOf(hostLabel, dish).filter { it.isNotBlank() }.joinToString(" · ")
        return (combined.ifBlank { url }).take(200)
    }

    private fun showAddRestaurantLinkDialog() {
        if (restaurantLinks.size >= 30) {
            android.widget.Toast.makeText(this, getString(R.string.restaurant_link_limit), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val box = Ui.box(this)
        val urlInput = Ui.field(this, getString(R.string.restaurant_link_url_hint), "", true).apply {
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(1500))
        }
        val titleInput = Ui.field(this, getString(R.string.restaurant_link_name_hint), "").apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        }
        val notesInput = Ui.field(this, getString(R.string.restaurant_link_notes_hint), "", true).apply {
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        box.addView(Ui.text(this, getString(R.string.restaurant_links_privacy_short), 12f).apply { setTextColor(Ui.muted) })
        box.addView(Ui.text(this, getString(R.string.restaurant_link_url_label), 14f, true))
        box.addView(urlInput)
        box.addView(Ui.text(this, getString(R.string.restaurant_link_name_label), 14f, true))
        box.addView(titleInput)
        box.addView(Ui.text(this, getString(R.string.restaurant_link_notes_label), 14f, true))
        box.addView(notesInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.restaurant_link_dialog_title)
            .setView(Ui.scroll(this, box))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(UiStrings.s(com.familyrecipes.android.R.string.ui_b58c7549c0), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val (cleanUrl, extractedTitle) = extractHttpUrlAndTitle(urlInput.text?.toString().orEmpty())
                if (cleanUrl == null) {
                    urlInput.error = getString(R.string.restaurant_link_url_invalid)
                    return@setOnClickListener
                }
                val typedTitle = titleInput.text?.toString().orEmpty().trim()
                val finalTitle = if (typedTitle.isNotEmpty()) typedTitle.take(200)
                    else defaultRestaurantLinkTitle(cleanUrl, extractedTitle)
                val platform = com.familyrecipes.android.util.LinkPlatform.fromUrl(cleanUrl)
                val link = ParsedExternalLink(
                    title = finalTitle,
                    url = cleanUrl,
                    source = platform.label,
                    thumbnail = null,
                    notes = notesInput.text?.toString().orEmpty().trim().takeIf { it.isNotEmpty() }
                )
                restaurantLinks.add(link)
                saveDraft()
                restaurantLinkAdapter.notifyDataSetChanged()
                android.widget.Toast.makeText(
                    this@EditRecipeActivity,
                    getString(R.string.restaurant_link_added, finalTitle),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun editRestaurantLink(position: Int) {
        val old = restaurantLinks.getOrNull(position) ?: return
        val box = Ui.box(this)
        val urlInput = Ui.field(this, getString(R.string.restaurant_link_url_hint), old.url, true).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(1000))
        }
        val titleInput = Ui.field(this, getString(R.string.restaurant_link_name_hint), old.title).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        }
        val notesInput = Ui.field(this, getString(R.string.restaurant_link_notes_hint), old.notes.orEmpty(), true).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        box.addView(Ui.text(this, getString(R.string.restaurant_link_url_label), 14f, true))
        box.addView(urlInput)
        box.addView(Ui.text(this, getString(R.string.link_title), 14f, true))
        box.addView(titleInput)
        box.addView(Ui.text(this, getString(R.string.restaurant_link_notes_label), 14f, true))
        box.addView(notesInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.restaurant_link_edit_title)
            .setView(Ui.scroll(this, box))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val (cleanUrl, extractedTitle) = extractHttpUrlAndTitle(urlInput.text?.toString().orEmpty())
                if (cleanUrl == null) {
                    urlInput.error = getString(R.string.restaurant_link_url_invalid)
                    return@setOnClickListener
                }
                val typedTitle = titleInput.text?.toString().orEmpty().trim()
                if (typedTitle.length > 200) {
                    titleInput.error = getString(R.string.link_title_required)
                    return@setOnClickListener
                }
                val finalTitle = if (typedTitle.isNotEmpty()) typedTitle else defaultRestaurantLinkTitle(cleanUrl, extractedTitle)
                val platform = com.familyrecipes.android.util.LinkPlatform.fromUrl(cleanUrl)
                restaurantLinks[position] = old.copy(
                    title = finalTitle,
                    url = cleanUrl,
                    source = platform.label,
                    notes = notesInput.text?.toString().orEmpty().trim()
                )
                saveDraft()
                restaurantLinkAdapter.notifyItemChanged(position)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun editExternalLink(position: Int) {
        val old=externalLinks[position]
        val box=Ui.box(this)
        val title=Ui.field(this,getString(R.string.link_title),old.title)
        val notes=Ui.field(this,getString(R.string.link_notes),old.notes.orEmpty(),true).apply {
            filters=arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        box.addView(Ui.text(this,getString(R.string.link_title)));box.addView(title)
        box.addView(Ui.text(this,getString(R.string.link_notes)));box.addView(notes)
        val dialog=AlertDialog.Builder(this).setTitle(R.string.link_edit).setView(Ui.scroll(this,box))
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(title.text.isNullOrBlank() || title.text.length>200) {title.error=getString(R.string.link_title_required);return@setOnClickListener}
            externalLinks[position]=old.copy(title=title.text.toString().trim(),notes=notes.text.toString())
            saveDraft();linkAdapter.notifyItemChanged(position);dialog.dismiss()
        } };dialog.show()
    }

    private fun showAddLinkDialog() {
        if (externalLinks.size >= 30) {
            android.widget.Toast.makeText(this, getString(R.string.link_limit), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_link, null)
        val etLinkUrl = dialogView.findViewById<EditText>(R.id.et_link_url)
        val progressParsing = dialogView.findViewById<ProgressBar>(R.id.progress_parsing)
        val tvParsingStatus = dialogView.findViewById<TextView>(R.id.tv_parsing_status)

        val dialog = AlertDialog.Builder(this)
            .setTitle(UiStrings.s(com.familyrecipes.android.R.string.ui_95aa68d84d))
            .setView(dialogView)
            .setPositiveButton(UiStrings.s(com.familyrecipes.android.R.string.ui_b58c7549c0), null)  // 先设置为null，稍后手动处理
            .setNegativeButton(UiStrings.s(com.familyrecipes.android.R.string.ui_625fb26b4b), null)
            .create()

        dialog.show()

        // 手动处理添加按钮点击
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val pastedText = etLinkUrl.text.toString().trim()

            if (pastedText.isEmpty()) {
                android.widget.Toast.makeText(this, UiStrings.s(com.familyrecipes.android.R.string.ui_64088b2054), android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // 禁用按钮，显示解析进度
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            etLinkUrl.isEnabled = false
            progressParsing.visibility = View.VISIBLE
            tvParsingStatus.visibility = View.VISIBLE
            tvParsingStatus.text = UiStrings.s(com.familyrecipes.android.R.string.ui_0e5444c7ee)

            // 使用后端API解析链接
            lifecycleScope.launch {
                try {
                    val request = ParseLinkRequest(pastedText = pastedText)
                    val response = ApiClient.getService().parseExternalLink(request)

                    if (response.isSuccessful && response.body()?.code == 200) {
                        // 解析成功
                        val parsed = response.body()?.data
                        if (parsed != null) {
                            val link = ParsedExternalLink(
                                title = parsed.title,
                                url = parsed.url,
                                source = parsed.source ?: UiStrings.s(com.familyrecipes.android.R.string.ui_7ddbe15c84),
                                thumbnail = parsed.thumbnail
                            )
                            externalLinks.add(link)
                            saveDraft()
                            linkAdapter.notifyDataSetChanged()

                            android.widget.Toast.makeText(
                                this@EditRecipeActivity,
                                getString(R.string.review_link_added,parsed.title),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            dialog.dismiss()
                        } else {
                            // 后端返回null
                            tvParsingStatus.text = UiStrings.s(com.familyrecipes.android.R.string.ui_15152fee56)
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                            etLinkUrl.isEnabled = true
                            progressParsing.visibility = View.GONE
                        }
                    } else {
                        // API返回错误
                        val errorMsg = getString(R.string.review_request_failed)
                        tvParsingStatus.text = errorMsg
                        android.widget.Toast.makeText(
                            this@EditRecipeActivity,
                            errorMsg,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()

                        // 恢复按钮状态
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                        etLinkUrl.isEnabled = true
                        progressParsing.visibility = View.GONE
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                    android.util.Log.e("EditRecipe", "解析链接异常", e)
                    tvParsingStatus.text = UiStrings.s(com.familyrecipes.android.R.string.ui_7ec65389b4)
                    android.widget.Toast.makeText(
                        this@EditRecipeActivity,
                        Ui.errorMessage(this@EditRecipeActivity,e),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()

                    // 恢复按钮状态
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    etLinkUrl.isEnabled = true
                    progressParsing.visibility = View.GONE
                }
            }
        }
    }

    /**
     * 设置权限选择
     */
    private fun setupPermission() {
        updatePermissionDisplay()
        // 异步拉取真实厨房与群组名称映射，杜绝将落在私人厨房的旧菜谱误显示为当前顶栏群厨房名称
        lifecycleScope.launch {
            runCatching {
                val ks = ApiClient.getService().getKitchens().body()?.data.orEmpty()
                kitchenNameById = ks.mapNotNull { k -> k.id?.let { it to UiStrings.kitchenName(k.name) } }.toMap()
                groupNameById = ks.mapNotNull { k -> k.groupId?.let { it to UiStrings.kitchenName(k.name) } }.toMap()
                updatePermissionDisplay()
            }
        }

        binding.layoutPermission.setOnClickListener {
            showPermissionDialog()
        }
    }

    /**
     * 更新权限显示（严格展示菜谱真实的归属厨房/共享群，不拿顶栏临时厨房名张冠李戴）
     */
    private fun updatePermissionDisplay() {
        val subtitle = when (selectedVisibility) {
            "public" -> UiStrings.s(com.familyrecipes.android.R.string.ui_034929bf43)
            "private" -> UiStrings.s(com.familyrecipes.android.R.string.ui_4d4d119aab)
            "group" -> {
                if (selectedGroupIds.isNotEmpty()) {
                    if (selectedGroupIds.size == 1) {
                        groupNameById[selectedGroupIds.first()]
                            ?: UiStrings.f(com.familyrecipes.android.R.string.shared_groups_count, 1)
                    } else {
                        UiStrings.f(com.familyrecipes.android.R.string.shared_groups_count, selectedGroupIds.size)
                    }
                } else {
                    val realName = targetKitchenId?.let { kitchenNameById[it] }
                        ?: targetOwnerGroupId?.let { groupNameById[it] }
                        ?: if (targetKitchenId == PreferenceManager.currentKitchenId) {
                            PreferenceManager.currentKitchenName?.let { UiStrings.kitchenName(it) }
                        } else null
                    realName ?: UiStrings.s(com.familyrecipes.android.R.string.ui_c0b80e2244)
                }
            }
            else -> UiStrings.s(com.familyrecipes.android.R.string.ui_c0b80e2244)
        }

        binding.tvPermissionSubtitle.text = subtitle
        saveDraft()
    }

    /**
     * 显示权限选择对话框
     */
    private fun showPermissionDialog() {
        val curKitchenLabel = UiStrings.kitchenName(
            PreferenceManager.currentKitchenName ?: UiStrings.s(com.familyrecipes.android.R.string.ui_c0b80e2244)
        )
        val options = listOf(
            getString(R.string.recipe_vis_current_kitchen, curKitchenLabel),
            UiStrings.s(com.familyrecipes.android.R.string.ui_012b318667),
            UiStrings.s(com.familyrecipes.android.R.string.ui_034929bf43),
            UiStrings.s(com.familyrecipes.android.R.string.ui_4d4d119aab)
        )

        val isCurrentKitchenGroup =
            selectedVisibility == "group" &&
                selectedGroupIds.isEmpty() &&
                targetKitchenId == PreferenceManager.currentKitchenId
        val checked = when {
            isCurrentKitchenGroup -> setOf(0)
            selectedVisibility == "group" -> setOf(1)
            selectedVisibility == "public" -> setOf(2)
            else -> setOf(3)
        }
        Ui.chooseSheet(this, UiStrings.s(com.familyrecipes.android.R.string.ui_f964950720), options, checked = checked) { picked ->
            when (picked.firstOrNull()) {
                0 -> {
                    selectedVisibility = "group"
                    selectedGroupIds.clear()
                    targetKitchenId = PreferenceManager.currentKitchenId
                    targetOwnerGroupId = PreferenceManager.currentGroupId
                    updatePermissionDisplay()
                }
                1 -> showGroupSelectionDialog()
                2 -> choosePublicVisibility()
                3 -> {
                    selectedVisibility = "private"
                    selectedGroupIds.clear()
                    updatePermissionDisplay()
                }
            }
        }
    }

    private fun choosePublicVisibility() {
        if (hasAnyImage()) {
            selectedVisibility = "public"
            selectedGroupIds.clear()
            updatePermissionDisplay()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.recipe_public_needs_image)
            .setMessage(R.string.recipe_public_needs_image_message)
            .setPositiveButton(R.string.recipe_add_image) { _, _ ->
                pickImageLauncher.launch("image/*")
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun hasAnyImage(): Boolean =
        selectedImages.isNotEmpty() || stepDrafts.any { !it.image.isNullOrBlank() }

    private fun ensurePublicImageCanSave(save: () -> Unit): Boolean {
        if (selectedVisibility != "public" || hasAnyImage()) return true
        AlertDialog.Builder(this)
            .setTitle(R.string.recipe_public_needs_image)
            .setMessage(R.string.recipe_public_needs_image_message)
            .setPositiveButton(R.string.recipe_add_image) { _, _ ->
                pickImageLauncher.launch("image/*")
            }
            .setNegativeButton(R.string.recipe_save_current_kitchen) { _, _ ->
                selectedVisibility = "group"
                selectedGroupIds.clear()
                targetKitchenId = PreferenceManager.currentKitchenId
                targetOwnerGroupId = PreferenceManager.currentGroupId
                updatePermissionDisplay()
                save()
            }
            .show()
        return false
    }

    /**
     * 显示群组选择对话框（多选）
     */
    private fun showGroupSelectionDialog() {
        lifecycleScope.launch {
            try {
                // 调用API获取用户的群组列表
                val response = ApiClient.getService().getGroupsList()

                if (response.isSuccessful && response.body()?.code == 200) {
                    val groups = response.body()?.data ?: emptyList()

                    if (groups.isEmpty()) {
                        android.widget.Toast.makeText(
                            this@EditRecipeActivity,
                            UiStrings.s(com.familyrecipes.android.R.string.ui_1a576128dc),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        return@launch
                    }

                    showGroupCheckboxDialog(groups)
                } else {
                    android.widget.Toast.makeText(
                        this@EditRecipeActivity,
                        UiStrings.s(com.familyrecipes.android.R.string.ui_6020ca1779),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                e.printStackTrace()
                Ui.toast(this@EditRecipeActivity,e)
            }
        }
    }

    /**
     * 显示群组多选对话框
     */
    private fun showGroupCheckboxDialog(groups: List<GroupChat>) {
        val selectable = groups.filter { it.id != null }
        if (selectable.isEmpty()) return
        val pending = selectedGroupIds.toMutableSet()
        if (selectedVisibility != "group" && pending.isEmpty()) PreferenceManager.currentGroupId?.let { pending.add(it) }
        val checked = selectable.indices.filter { selectable[it].id in pending }.toSet()

        Ui.chooseSheet(
            this,
            UiStrings.s(com.familyrecipes.android.R.string.ui_8194d1e012),
            selectable.map { it.name },
            checked = checked,
            multi = true,
            showAll = false,
            validate = { chosen ->
                if (chosen.isEmpty()) {
                    android.widget.Toast.makeText(this, R.string.review_groups_required, android.widget.Toast.LENGTH_LONG).show()
                    false
                } else true
            }
        ) { chosen ->
            selectedVisibility = "group"
            selectedGroupIds.clear()
            selectedGroupIds.addAll(chosen.mapNotNull { selectable[it].id })
            updatePermissionDisplay()
        }
    }

    private fun setupPublishButton() {
        binding.btnPublish.setOnClickListener {
            val title = binding.etRecipeTitle.text.toString().trim()

            if (title.isEmpty()) {
                binding.etRecipeTitle.error = UiStrings.s(com.familyrecipes.android.R.string.ui_9b90f55e19)
                return@setOnClickListener
            }

            if(stepDrafts.any{it.text.isBlank()}){android.widget.Toast.makeText(this,UiStrings.s(com.familyrecipes.android.R.string.ui_c2c9ef4b52),android.widget.Toast.LENGTH_LONG).show();return@setOnClickListener}
            if(timeField.text.isNotBlank() && (timeField.text.toString().toIntOrNull()?.let{it in 1..10080}!=true)){timeField.error=UiStrings.s(com.familyrecipes.android.R.string.ui_f94651d354);return@setOnClickListener}
            if (recipeId != null) {
                updateRecipe()
            } else if(adaptSourceId!=null) {
                AlertDialog.Builder(this).setTitle(R.string.adapt_save_title).setMessage(R.string.adapt_save_message)
                    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.adapt_save){_,_->publishRecipe()}.show()
            } else {
                publishRecipe()
            }
        }
    }

    private fun publishRecipe() {
        if (!ensurePublicImageCanSave(::publishRecipe)) return
        // 禁用发布按钮，防止重复提交
        saveDraft()
        setEditingEnabled(false)
        binding.btnPublish.isEnabled = false
        binding.btnPublish.text = UiStrings.s(com.familyrecipes.android.R.string.ui_27d8a2fa6b)

        lifecycleScope.launch {
            try {
                // 1. 上传图片（如果有）
                val imageUrls = if (selectedImages.isNotEmpty()) {
                    uploadImages()
                } else {
                    emptyList()
                }

                // 2. 准备菜谱数据
                val title = binding.etRecipeTitle.text.toString().trim()
                val content = binding.etRecipeContent.text.toString().trim()
                val tags = parseTags(binding.etTags.text.toString())
                val currentUserId = com.familyrecipes.android.data.local.PreferenceManager.userId

                val recipe = Recipe(
                    id = null,
                    name = title,
                    description = content,
                    coverImage = imageUrls.firstOrNull { photoMeta[it]?.category == "cover" } ?: imageUrls.firstOrNull(),
                    images = imageUrls.mapIndexed { index,url -> (photoMeta[selectedImages.getOrNull(index)?.toString()] ?: RecipeImage(url)).copy(url=url,position=index) }, // 主图
                    cookingTime = timeField.text.toString().toIntOrNull(),
                    difficulty = null,
                    servings = null,
                    creatorId = if (currentUserId > 0) currentUserId else null,
                    viewCount = null,
                    favoriteCount = null,
                    dislikeCount = null,
                    recentlyCookedCount = null,
                    createdAt = null,
                    // 权限信息
                    visibility = selectedVisibility,
                    sharedGroupIds = if (selectedGroupIds.isNotEmpty()) {
                        com.google.gson.Gson().toJson(selectedGroupIds)
                    } else null,
                    kitchenId = if(adaptSourceId!=null) kitchenId else targetKitchenId ?: com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId,
                    ownerGroupId = targetOwnerGroupId ?: com.familyrecipes.android.data.local.PreferenceManager.currentGroupId,
                    creator = null,
                    tags = null,
                    ingredients = null,
                    steps = null,
                    externalRecipes = null,
                    cooks = null,
                    isFavorite = null,
                    isDisliked = null
                )

                // 3. 准备标签数据
                val tagObjects = tags.map { tagValue ->
                    RecipeTag(
                        id = null,
                        recipeId = null,
                        tagType = "custom", // 自定义标签都是custom类型
                        tagValue = tagValue
                    )
                }

                // 4. 准备外部链接数据
                val externalRecipeObjects = externalLinks.mapIndexed { index, link ->
                    ExternalRecipe(
                        id = null,
                        recipeId = null,
                        title = link.title,
                        url = link.url,
                        source = link.source,
                        thumbnail = link.thumbnail,
                        notes = link.notes,
                        sortOrder = index,
                        addedBy = if (currentUserId > 0) currentUserId else null,
                        createdAt = null
                    )
                }

                val restaurantLinkObjects = restaurantLinks.mapIndexed { index, link ->
                    RestaurantLink(
                        id = null,
                        recipeId = null,
                        title = link.title,
                        url = link.url,
                        source = link.source,
                        notes = link.notes,
                        sortOrder = index,
                        addedBy = if (currentUserId > 0) currentUserId else null,
                        createdAt = null
                    )
                }

                // 5. 创建请求对象
                val request = CreateRecipeRequest(
                    recipe = recipe,
                    tags = tagObjects.filter{it.tagType!="taste" && it.tagType!="cuisine"} + tasteTags() + cuisineTags(),
                    ingredients = prepareIngredients(),
                    steps = preparedSteps(),
                    cookUserIds = null, // 暂时不处理会做的人
                    externalRecipes = externalRecipeObjects,  // 添加外部做法链接
                    restaurantLinks = restaurantLinkObjects   // 添加外部饭店/外卖链接
                )

                // 6. 调用API创建菜谱
                val response = ApiClient.getService().createRecipe(request.copy(recipe=request.recipe.copy(sourceRecipeId=adaptSourceId)))

                if (response.isSuccessful && response.body()?.code == 200) {
                    android.widget.Toast.makeText(this@EditRecipeActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_6c6eb30524), android.widget.Toast.LENGTH_SHORT).show()
                    saved=true
                    DraftWrites.clear(account,draftKey)
                    setResult(RESULT_OK)
                    finish()
                } else {
                    Ui.ok(response)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                Ui.toast(this@EditRecipeActivity,e)
                e.printStackTrace()
            } finally {
                setEditingEnabled(true)
                binding.btnPublish.isEnabled = true
                binding.btnPublish.text = UiStrings.s(com.familyrecipes.android.R.string.ui_65a5713f64)
            }
        }
    }

    private fun updateRecipe() {
        if (!ensurePublicImageCanSave(::updateRecipe)) return
        // 禁用按钮，防止重复提交
        saveDraft()
        setEditingEnabled(false)
        binding.btnPublish.isEnabled = false
        binding.btnPublish.text = UiStrings.s(com.familyrecipes.android.R.string.ui_2a33020e5b)

        lifecycleScope.launch {
            try {
                // 1. 上传新图片（如果有）
                val imageUrls = if (selectedImages.isNotEmpty()) {
                    uploadImages()
                } else {
                    // 保留原有封面
                    emptyList()
                }

                // 2. 准备菜谱数据
                val title = binding.etRecipeTitle.text.toString().trim()
                val content = binding.etRecipeContent.text.toString().trim()
                val tags = parseTags(binding.etTags.text.toString())

                val recipe = Recipe(
                    id = recipeId,
                    name = title,
                    description = content,
                    coverImage = imageUrls.firstOrNull { photoMeta[it]?.category == "cover" } ?: imageUrls.firstOrNull(),
                    images = imageUrls.mapIndexed { index,url -> (photoMeta[selectedImages.getOrNull(index)?.toString()] ?: RecipeImage(url)).copy(url=url,position=index) },
                    cookingTime = timeField.text.toString().toIntOrNull(),
                    difficulty = existingRecipe?.difficulty,
                    servings = existingRecipe?.servings,
                    creatorId = existingRecipe?.creatorId,
                    viewCount = null,
                    favoriteCount = null,
                    dislikeCount = null,
                    recentlyCookedCount = null,
                    createdAt = null,
                    // 权限信息
                    visibility = selectedVisibility,
                    sharedGroupIds = if (selectedGroupIds.isNotEmpty()) {
                        com.google.gson.Gson().toJson(selectedGroupIds)
                    } else null,
                    kitchenId = if(adaptSourceId!=null) kitchenId else targetKitchenId ?: existingRecipe?.kitchenId ?: com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId,
                    ownerGroupId = targetOwnerGroupId ?: existingRecipe?.ownerGroupId
                        ?: com.familyrecipes.android.data.local.PreferenceManager.currentGroupId,
                    creator = null,
                    tags = null,
                    ingredients = null,
                    steps = null,
                    externalRecipes = null,
                    cooks = null,
                    isFavorite = null,
                    isDisliked = null
                )

                // 3. 准备标签数据
                val tagObjects = tags.map { tagValue ->
                    RecipeTag(
                        id = null,
                        recipeId = recipeId,
                        tagType = "custom",
                        tagValue = tagValue
                    )
                }

                // 4. 准备外部链接数据
                val currentUserId = com.familyrecipes.android.data.local.PreferenceManager.userId
                val externalRecipeObjects = externalLinks.mapIndexed { index, link ->
                    ExternalRecipe(
                        id = null,
                        recipeId = recipeId,
                        title = link.title,
                        url = link.url,
                        source = link.source,
                        thumbnail = link.thumbnail,
                        notes = link.notes,
                        sortOrder = index,
                        addedBy = if (currentUserId > 0) currentUserId else null,
                        createdAt = null
                    )
                }

                val restaurantLinkObjects = restaurantLinks.mapIndexed { index, link ->
                    RestaurantLink(
                        id = null,
                        recipeId = recipeId,
                        title = link.title,
                        url = link.url,
                        source = link.source,
                        notes = link.notes,
                        sortOrder = index,
                        addedBy = if (currentUserId > 0) currentUserId else null,
                        createdAt = null
                    )
                }

                // 5. 创建请求对象
                val request = CreateRecipeRequest(
                    recipe = recipe,
                    tags = tagObjects.filter{it.tagType!="taste" && it.tagType!="cuisine"} + tasteTags() + cuisineTags(),
                    ingredients = prepareIngredients(),
                    steps = preparedSteps(),
                    cookUserIds = null,
                    externalRecipes = externalRecipeObjects,  // 添加外部做法链接
                    restaurantLinks = restaurantLinkObjects   // 添加外部饭店/外卖链接
                )

                // 6. 调用API更新菜谱
                val response = ApiClient.getService().updateRecipe(recipeId!!, request)

                if (response.isSuccessful && response.body()?.code == 200) {
                    android.widget.Toast.makeText(this@EditRecipeActivity, UiStrings.s(com.familyrecipes.android.R.string.ui_fbd2495eab), android.widget.Toast.LENGTH_SHORT).show()
                    saved=true
                    DraftWrites.clear(account,draftKey)
                    setResult(RESULT_OK)
                    finish()
                } else {
                    Ui.ok(response)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                Ui.toast(this@EditRecipeActivity,e)
                e.printStackTrace()
            } finally {
                setEditingEnabled(true)
                binding.btnPublish.isEnabled = true
                binding.btnPublish.text = UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c)
            }
        }
    }

    private suspend fun uploadImages(): List<String> {
        val uploadedUrls = mutableListOf<String>()
        for (uri in selectedImages.toList()) {
            if(uri.scheme=="https" || uri.scheme=="http") { uploadedUrls.add(uri.toString());continue }
            val file = uriToFile(uri)
            try {
                val body = MultipartBody.Part.createFormData("file", file.name,
                    file.asRequestBody("image/*".toMediaTypeOrNull()))
                val response = ApiClient.getService().uploadImage(body,photoMeta[uri.toString()]?.category ?: "screenshot")
                val url = response.body()?.data
                if (!response.isSuccessful || response.body()?.code != 200 || url.isNullOrBlank()) {
                    throw java.io.IOException(UiStrings.s(com.familyrecipes.android.R.string.ui_aab38be60f))
                }
                uploadedUrls.add(url)
                val index=selectedImages.indexOf(uri)
                if(index>=0) {
                    photoMeta[url]=(photoMeta.remove(uri.toString()) ?: RecipeImage(url)).copy(url=url)
                    selectedImages[index]=Uri.parse(url)
                    stepDrafts.forEach{if(it.image==uri.toString())it.image=url}
                    saveDraft()
                }
            } finally { file.delete() }
        }
        return uploadedUrls
    }

    private fun uriToFile(uri: Uri): File {
        val inputStream = contentResolver.openInputStream(uri)
        val tempFile = File(cacheDir, "temp_${System.currentTimeMillis()}.jpg")
        val outputStream = FileOutputStream(tempFile)

        inputStream?.use { input ->
            outputStream.use { output ->
                input.copyTo(output)
            }
        }

        return tempFile
    }

    /**
     * 解析tag输入
     * 支持#开头的tag，用空格分隔
     * 例如：#午餐 #家常菜 #快手 -> ["午餐", "家常菜", "快手"]
     */
    private fun parseTags(input: String): List<String> =
        com.familyrecipes.android.util.RecipeEditorRules.labels(input.replace(Regex("\\s+#"),","))

    /**
     * 加载现有菜谱数据
     */
    private fun loadExistingRecipe(id: Long) {
        lifecycleScope.launch {
            try {
                val response = ApiClient.getService().getRecipeDetail(id, original = true)
                if (response.isSuccessful && response.body()?.code == 200) {
                    existingRecipe = response.body()?.data
                    displayExistingRecipe(existingRecipe!!)
                    if(adaptSourceId!=null) {
                        val customTitle = preservedCustomTitleOnAdapt?.takeIf { it.isNotBlank() }
                        preservedCustomTitleOnAdapt = null
                        binding.etRecipeTitle.setText(customTitle ?: existingRecipe!!.name)
                        selectedVisibility="group"
                        selectedGroupIds.clear()
                        targetKitchenId = PreferenceManager.currentKitchenId
                        targetOwnerGroupId = PreferenceManager.currentGroupId
                        updatePermissionDisplay()
                    }
                    refreshAdaptBanner()
                    draftReady=true
                    setEditingEnabled(true)
                    binding.btnPublish.isEnabled=true
                    binding.etRecipeTitle.isEnabled=true;binding.etRecipeContent.isEnabled=true;binding.etTags.isEnabled=true
                    saveDraft()
                } else {
                    android.widget.Toast.makeText(
                        this@EditRecipeActivity,
                        UiStrings.s(com.familyrecipes.android.R.string.ui_b38754def3),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    finish()
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                Ui.toast(this@EditRecipeActivity,e)
                e.printStackTrace()
                finish()
            }
        }
    }

    /**
     * 显示现有菜谱数据
     */
    private fun displayExistingRecipe(recipe: Recipe) {
        ingredientField.setText(recipe.ingredients.orEmpty().joinToString("\n"){"${it.ingredient?.name.orEmpty()} | ${it.amount.orEmpty()}"});timeField.setText(recipe.cookingTime?.toString().orEmpty());tasteField.setText(recipe.tags.orEmpty().filter{it.tagType=="taste"}.joinToString("、"){it.tagValue});stepDrafts.clear();stepDrafts.addAll(recipe.steps.orEmpty().map{StepDraft(it.description,it.image,it.duration)});drawSteps()
        cuisineField.setText(recipe.tags.orEmpty().filter{it.tagType=="cuisine"}.joinToString("、"){it.tagValue})
        // 填充菜名
        binding.etRecipeTitle.setText(recipe.name)

        // 填充内容描述
        binding.etRecipeContent.setText(recipe.description)

        // 填充tags（确保带#号显示）
        val tagsText = recipe.tags?.filter{it.tagType!="taste" && it.tagType!="cuisine"}?.joinToString(" ") {
            if (it.tagValue.startsWith("#")) {
                it.tagValue
            } else {
                "#${it.tagValue}"
            }
        } ?: ""
        binding.etTags.setText(tagsText)

        // 加载外部链接
        externalLinks.clear()
        recipe.externalRecipes?.forEach { externalRecipe ->
            val link = ParsedExternalLink(
                title = externalRecipe.title,
                url = externalRecipe.url,
                source = externalRecipe.source ?: UiStrings.s(com.familyrecipes.android.R.string.ui_7ddbe15c84),
                thumbnail = externalRecipe.thumbnail,
                notes = externalRecipe.notes
            )
            externalLinks.add(link)
        }
        linkAdapter.notifyDataSetChanged()

        // 加载饭店/外卖链接（改编他人菜谱时不复制他人的私人饭店链接）
        restaurantLinks.clear()
        if (adaptSourceId == null || recipe.creatorId == PreferenceManager.userId) {
            recipe.restaurantLinks?.forEach { rl ->
                restaurantLinks.add(
                    ParsedExternalLink(
                        title = rl.title,
                        url = rl.url,
                        source = rl.source ?: UiStrings.s(com.familyrecipes.android.R.string.ui_7ddbe15c84),
                        thumbnail = null,
                        notes = rl.notes
                    )
                )
            }
        }
        restaurantLinkAdapter.notifyDataSetChanged()

        // 加载权限信息（忠实还原该菜谱真实的归属厨房与群组）
        targetKitchenId = recipe.kitchenId
        targetOwnerGroupId = recipe.ownerGroupId
        selectedVisibility = recipe.visibility?.takeIf { it == "group" || it == "private" } ?: "public"
        selectedGroupIds.clear()
        recipe.sharedGroupIds?.let { json ->
            try {
                val groupIds = com.google.gson.Gson().fromJson(json, Array<Long>::class.java)
                selectedGroupIds.addAll(groupIds)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        updatePermissionDisplay()

        val photos=recipe.images?.takeIf { it.isNotEmpty() } ?: listOfNotNull(recipe.coverImage?.let { RecipeImage(it,"cover") })
        selectedImages.clear();selectedImages.addAll(photos.map { Uri.parse(it.url) })
        photoMeta.clear();photos.forEach { photoMeta[it.url]=it }
        imageAdapter.notifyDataSetChanged()
    }

    private fun refreshAdaptBanner() {
        if (!::adaptBannerView.isInitialized) return
        if (adaptSourceId != null && recipeId == null && existingRecipe != null) {
            adaptBannerView.text = getString(R.string.similar_adapt_banner, existingRecipe!!.name)
            adaptBannerView.visibility = View.VISIBLE
            similarBox.visibility = View.GONE
        } else {
            adaptBannerView.visibility = View.GONE
        }
    }

    private fun hasBodyContentEntered(): Boolean =
        !binding.etRecipeContent.text.isNullOrBlank() ||
            ingredientField.text.isNotBlank() ||
            stepDrafts.any { it.text.isNotBlank() || !it.image.isNullOrBlank() } ||
            selectedImages.isNotEmpty() ||
            externalLinks.isNotEmpty() ||
            restaurantLinks.isNotEmpty()

    /**
     * 输入菜名时的实时去重与复用辅助（仅在新建空白菜谱时触发）：
     * 展示「我已创建」「家人已建」「公开菜谱」中的同名/近义菜，支持一键「采纳」「去修改」或「Copy编辑」。
     */
    private fun scheduleSimilarRecipeLookup(rawTitle: String) {
        if (!::similarBox.isInitialized) return
        similarLookupJob?.cancel()
        if (!draftReady || recipeId != null || adaptSourceId != null || !PreferenceManager.isLoggedIn()) {
            similarBox.visibility = View.GONE
            return
        }
        val query = rawTitle.trim()
        if (query.length < 2 || query == dismissedSimilarQuery) {
            similarBox.visibility = View.GONE
            return
        }
        similarLookupJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(360)
            try {
                val items = Ui.data(ApiClient.getService().similarRecipes(query))
                if (binding.etRecipeTitle.text?.toString()?.trim() != query ||
                    recipeId != null ||
                    adaptSourceId != null ||
                    query == dismissedSimilarQuery
                ) {
                    return@launch
                }
                if (items.isEmpty()) {
                    similarBox.visibility = View.GONE
                    return@launch
                }
                renderSimilarCandidates(query, items)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                similarBox.visibility = View.GONE
            }
        }
    }

    private fun renderSimilarCandidates(query: String, items: List<SimilarRecipeCandidate>) {
        val d = resources.displayMetrics.density
        fun px(dpVal: Int) = (dpVal * d).toInt()
        similarBox.removeAllViews()

        val head = Ui.row(this)
        head.addView(
            Ui.text(this, getString(R.string.similar_card_title), 12.5f, true).apply {
                setTextColor(Ui.primaryDark)
                setPadding(0, 0, px(6), 0)
            },
            android.widget.LinearLayout.LayoutParams(0, -2, 1f)
        )
        head.addView(
            TextView(this).apply {
                text = getString(R.string.similar_dismiss_new)
                textSize = 11.5f
                setTextColor(Ui.muted)
                setPadding(px(6), px(2), px(2), px(2))
                setOnClickListener {
                    dismissedSimilarQuery = query
                    similarBox.visibility = View.GONE
                }
            }
        )
        similarBox.addView(head, android.widget.LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(6) })

        items.forEachIndexed { idx, item ->
            if (idx > 0) {
                similarBox.addView(
                    View(this).apply { setBackgroundColor(Ui.outlineSoft) },
                    android.widget.LinearLayout.LayoutParams(-1, 1).apply {
                        topMargin = px(6)
                        bottomMargin = px(6)
                    }
                )
            }
            val row = Ui.row(this).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            if (!item.coverImage.isNullOrBlank()) {
                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Ui.pale)
                        cornerRadius = px(8).toFloat()
                    }
                    clipToOutline = true
                }
                row.addView(thumb, android.widget.LinearLayout.LayoutParams(px(40), px(40)).apply { marginEnd = px(8) })
                com.bumptech.glide.Glide.with(this)
                    .load(com.familyrecipes.android.util.MediaImages.model(item.coverImage))
                    .placeholder(R.drawable.placeholder_recipe)
                    .centerCrop()
                    .into(thumb)
            }

            val middle = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
            }
            val titleRow = Ui.row(this)
            val (badgeText, badgeTextColor, badgeBgColor) = when (item.relation) {
                "mine" -> Triple(
                    getString(R.string.similar_badge_mine),
                    Ui.primaryDark,
                    Ui.pale
                )
                "family" -> Triple(
                    if (!item.creatorName.isNullOrBlank()) getString(R.string.similar_badge_family, item.creatorName)
                    else getString(R.string.similar_badge_family_anon),
                    getColor(R.color.icon_kitchen),
                    getColor(R.color.icon_kitchen_soft)
                )
                else -> Triple(
                    getString(R.string.similar_badge_public),
                    Ui.ink,
                    Ui.surfaceAlt
                )
            }
            titleRow.addView(
                TextView(this).apply {
                    text = badgeText
                    textSize = 10.5f
                    paint.isFakeBoldText = true
                    setTextColor(badgeTextColor)
                    setPadding(px(6), px(1), px(6), px(1))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(badgeBgColor)
                        cornerRadius = px(6).toFloat()
                    }
                },
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(5) }
            )
            titleRow.addView(
                TextView(this).apply {
                    text = item.name
                    textSize = 14f
                    paint.isFakeBoldText = true
                    setTextColor(Ui.ink)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                android.widget.LinearLayout.LayoutParams(0, -2, 1f)
            )
            middle.addView(titleRow)

            val metaParts = buildList {
                item.ingredientPreview?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (item.stepCount > 0) add(getString(R.string.similar_steps_unit, item.stepCount))
                item.cookingTime?.takeIf { it > 0 }?.let {
                    add(UiStrings.f(R.string.minutes_value, it))
                }
            }
            if (metaParts.isNotEmpty()) {
                middle.addView(
                    TextView(this).apply {
                        text = metaParts.joinToString(" · ")
                        textSize = 11.5f
                        setTextColor(Ui.muted)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, px(2), 0, 0)
                    }
                )
            }
            row.addView(middle, android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(6) })

            val actions = Ui.row(this)
            // 动作 1：采纳（直接查看并使用现成菜谱，不重复录入）
            actions.addView(
                Ui.pillButton(this, getString(R.string.similar_btn_adopt)) {
                    adoptSimilarRecipe(item)
                }.apply {
                    textSize = 11.5f
                    minHeight = px(30)
                    minimumHeight = px(30)
                    setPadding(px(9), px(2), px(9), px(2))
                },
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(4) }
            )
            // 动作 2：本人已建 ->「去修改」；家人/公开库 ->「Copy编辑」
            val secondLabel = getString(
                if (item.relation == "mine") R.string.similar_btn_edit_mine
                else R.string.similar_btn_copy_edit
            )
            actions.addView(
                Ui.pillButton(this, secondLabel) {
                    if (item.relation == "mine") {
                        confirmIfDraftDirty(item.name) { switchToEditMyExistingRecipe(item) }
                    } else {
                        confirmIfDraftDirty(item.name) { switchToCopyEditRecipe(item) }
                    }
                }.apply {
                    textSize = 11.5f
                    minHeight = px(30)
                    minimumHeight = px(30)
                    setPadding(px(9), px(2), px(9), px(2))
                    setTextColor(Ui.primaryDark)
                }
            )
            row.addView(actions)
            similarBox.addView(row)
        }
        similarBox.visibility = View.VISIBLE
    }

    private fun confirmIfDraftDirty(targetName: String, proceed: () -> Unit) {
        if (!hasBodyContentEntered()) {
            proceed()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.similar_replace_draft_confirm, targetName))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> proceed() }
            .show()
    }

    private fun adoptSimilarRecipe(item: SimilarRecipeCandidate) {
        val emptyBody = !hasBodyContentEntered()
        if (emptyBody) {
            saved = true
            lifecycleScope.launch { runCatching { DraftWrites.clear(account, draftKey) } }
        }
        startActivity(Intent(this, RecipeDetailActivity::class.java).putExtra("recipe_id", item.id))
        if (emptyBody) finish()
    }

    private fun switchToEditMyExistingRecipe(item: SimilarRecipeCandidate) {
        similarLookupJob?.cancel()
        similarBox.visibility = View.GONE
        lifecycleScope.launch { runCatching { DraftWrites.clear(account, draftKey) } }
        recipeId = item.id
        adaptSourceId = null
        draftKey = "recipe:${item.id}:${kitchenId ?: "none"}"
        binding.toolbar.title = UiStrings.s(com.familyrecipes.android.R.string.ui_55a6506c29)
        binding.btnPublish.text = UiStrings.s(com.familyrecipes.android.R.string.ui_be5fbbe34c)
        setEditingEnabled(false)
        loadExistingRecipe(item.id)
        android.widget.Toast.makeText(
            this,
            getString(R.string.similar_editing_mine_toast, item.name),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun switchToCopyEditRecipe(item: SimilarRecipeCandidate) {
        similarLookupJob?.cancel()
        similarBox.visibility = View.GONE
        val typedTitle = binding.etRecipeTitle.text?.toString()?.trim().orEmpty()
        // 若用户已输入更具体的自家菜名（如“外婆红烧肉”而源菜谱为“红烧肉”），保留用户输入的菜名
        preservedCustomTitleOnAdapt =
            if (typedTitle.length > item.name.length && typedTitle.contains(item.name)) typedTitle else null
        recipeId = null
        adaptSourceId = item.id
        setEditingEnabled(false)
        loadExistingRecipe(item.id)
        android.widget.Toast.makeText(
            this,
            getString(R.string.similar_copied_toast, item.name),
            android.widget.Toast.LENGTH_LONG
        ).show()
    }
}

/**
 * 图片网格适配器
 */
class ImageGridAdapter(
    private val images: MutableList<Uri>,
    private val onRemove: (Int) -> Unit,
    private val onEdit: (Int) -> Unit,
    private val onAddClick: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        const val TYPE_IMAGE = 0
        const val TYPE_ADD = 1
    }

    override fun getItemViewType(position: Int): Int {
        return if (position < images.size) TYPE_IMAGE else TYPE_ADD
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == TYPE_IMAGE) {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_image_preview, parent, false)
            ImageViewHolder(view)
        } else {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_add_image, parent, false)
            AddImageViewHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is ImageViewHolder -> {
                com.bumptech.glide.Glide.with(holder.itemView).load(com.familyrecipes.android.util.MediaImages.model(images[position].toString()))
                    .signature(com.bumptech.glide.signature.ObjectKey(PreferenceManager.userId)).into(holder.imageView)
                holder.imageView.setOnClickListener { val i=holder.bindingAdapterPosition;if(i!=RecyclerView.NO_POSITION)onEdit(i) }
                holder.btnDelete.setOnClickListener {
                    val i=holder.bindingAdapterPosition;if(i!=RecyclerView.NO_POSITION)onRemove(i)
                }
            }
            is AddImageViewHolder -> {
                holder.itemView.setOnClickListener {
                    onAddClick()
                }
            }
        }
    }

    override fun getItemCount(): Int = images.size + 1 // +1 for add button

    class ImageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imageView: ImageView = view.findViewById(R.id.iv_image)
        val btnDelete: View = view.findViewById(R.id.btn_delete)
    }

    class AddImageViewHolder(view: View) : RecyclerView.ViewHolder(view)
}

/**
 * 外部链接适配器
 */
class ExternalLinkAdapter(
    private val links: MutableList<EditRecipeActivity.ParsedExternalLink>,
    private val onDeleteClick: (Int)->Unit,
    private val onEdit: (Int)->Unit,
    private val onMove: (Int,Int)->Unit
): RecyclerView.Adapter<ExternalLinkAdapter.LinkViewHolder>() {
    class LinkViewHolder(val box:android.widget.LinearLayout):RecyclerView.ViewHolder(box)
    override fun getItemCount()=links.size
    override fun onCreateViewHolder(parent:android.view.ViewGroup,type:Int)=LinkViewHolder(Ui.card(parent.context))
    override fun onBindViewHolder(holder:LinkViewHolder,position:Int) {
        val c=holder.box.context;val link=links[position];val box=holder.box;box.removeAllViews()
        val header=Ui.row(c)
        val platform=com.familyrecipes.android.util.LinkPlatform.fromUrl(link.url)
        header.addView(android.widget.ImageView(c).apply {
            setImageDrawable(com.familyrecipes.android.ui.design.PlatformBadge(platform))
            contentDescription=platform.label
        },android.widget.LinearLayout.LayoutParams((40*c.resources.displayMetrics.density).toInt(),(40*c.resources.displayMetrics.density).toInt()))
        header.addView(Ui.text(c,"${position+1}. ${link.title}",18f,true).apply {
            setPadding((12*c.resources.displayMetrics.density).toInt(),0,0,0)
        },android.widget.LinearLayout.LayoutParams(0,-2,1f))
        box.addView(header)
        box.addView(Ui.text(c,link.url,14f))
        box.addView(Ui.text(c,link.notes?.takeIf{it.isNotBlank()} ?: c.getString(R.string.link_notes_empty),16f))
        val moreButton=Ui.button(c,c.getString(R.string.recipe_more_short)) {
            val current=holder.bindingAdapterPosition
            if(current!=RecyclerView.NO_POSITION) {
                android.widget.PopupMenu(c,header).apply {
                    menu.add(0,1,0,R.string.link_edit)
                    menu.add(0,2,1,R.string.link_up).isEnabled=current>0
                    menu.add(0,3,2,R.string.link_down).isEnabled=current<links.lastIndex
                    menu.add(0,4,3,R.string.link_delete)
                    setOnMenuItemClickListener { item ->
                        when(item.itemId){1->onEdit(current);2->onMove(current,-1);3->onMove(current,1);4->onDeleteClick(current)}
                        true
                    }
                    show()
                }
            }
        }
        header.addView(moreButton)
        box.setOnClickListener{val i=holder.bindingAdapterPosition;if(i!=RecyclerView.NO_POSITION)onEdit(i)}
    }
}
