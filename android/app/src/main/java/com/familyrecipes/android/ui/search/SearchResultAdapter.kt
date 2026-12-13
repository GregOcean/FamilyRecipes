package com.familyrecipes.android.ui.search

import com.familyrecipes.android.ui.design.UiStrings
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.familyrecipes.android.R
import com.familyrecipes.android.data.model.SearchItem
import com.familyrecipes.android.databinding.ItemSearchRecipeBinding
import com.familyrecipes.android.databinding.ItemSearchIngredientBinding

/**
 * 搜索结果适配器 - 支持混合显示菜谱和食材
 */
class SearchResultAdapter(
    private val items: List<SearchItem>,
    private val onRecipeClick: (SearchItem) -> Unit,
    private val onIngredientClick: (SearchItem) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_RECIPE = 0
        private const val TYPE_INGREDIENT = 1
    }

    override fun getItemViewType(position: Int): Int {
        return if (items[position].type == "recipe") TYPE_RECIPE else TYPE_INGREDIENT
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            TYPE_RECIPE -> {
                val binding = ItemSearchRecipeBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
                RecipeViewHolder(binding)
            }
            else -> {
                val binding = ItemSearchIngredientBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
                IngredientViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = items[position]
        when (holder) {
            is RecipeViewHolder -> holder.bind(item, onRecipeClick)
            is IngredientViewHolder -> holder.bind(item, onIngredientClick)
        }
    }

    override fun getItemCount() = items.size

    class RecipeViewHolder(private val binding: ItemSearchRecipeBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SearchItem, onClick: (SearchItem) -> Unit) {
            binding.tvRecipeName.text = item.name
            binding.tvRecipeDescription.text = item.description ?: UiStrings.s(com.familyrecipes.android.R.string.ui_8c3ec9dfd5)

            // 加载封面图片：无真图时直接隐藏图片位，把空间留给文字内容
            if (!item.coverImageUrl.isNullOrEmpty()) {
                binding.ivRecipeCover.visibility = android.view.View.VISIBLE
                Glide.with(binding.root.context)
                    .load(com.familyrecipes.android.util.MediaImages.model(item.coverImageUrl))
                    .signature(com.bumptech.glide.signature.ObjectKey(com.familyrecipes.android.data.local.PreferenceManager.userId))
                    .placeholder(R.drawable.placeholder_recipe)
                    .error(R.drawable.placeholder_recipe)
                    .centerCrop()
                    .into(binding.ivRecipeCover)
            } else {
                Glide.with(binding.root.context).clear(binding.ivRecipeCover)
                binding.ivRecipeCover.visibility = android.view.View.GONE
            }

            // 显示难度和时间
            binding.tvDifficulty.text = when (item.difficulty) {
                "easy" -> UiStrings.s(com.familyrecipes.android.R.string.enum_d517acb6)
                "medium" -> UiStrings.s(com.familyrecipes.android.R.string.enum_24ebacb2)
                "hard" -> UiStrings.s(com.familyrecipes.android.R.string.enum_d6f39fd5)
                else -> UiStrings.s(com.familyrecipes.android.R.string.ui_1622dc9b6b)
            }
            binding.tvCookTime.text = item.cookTime?.let { UiStrings.f(com.familyrecipes.android.R.string.minutes_value, it) } ?: UiStrings.s(com.familyrecipes.android.R.string.ui_1622dc9b6b)

            binding.root.setOnClickListener { onClick(item) }
        }
    }

    class IngredientViewHolder(private val binding: ItemSearchIngredientBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SearchItem, onClick: (SearchItem) -> Unit) {
            binding.tvIngredientName.text = item.name
            binding.tvIngredientCategory.text = item.category?.let{UiStrings.domain(it)} ?: UiStrings.s(R.string.review_other_photo)

            binding.ivIngredientIcon.imageTintList=null
            binding.ivIngredientIcon.setImageDrawable(com.familyrecipes.android.util.IngredientIcon.drawable(item.name,item.category.orEmpty()))
            binding.root.setOnClickListener { onClick(item) }
        }
    }
}

