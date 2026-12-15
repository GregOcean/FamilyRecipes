package com.familyrecipes.android.data.model

import com.google.gson.annotations.SerializedName

/**
 * API统一响应格式
 */
data class ApiResponse<T>(
    val code: Int,
    val message: String,
    val data: T?
)

/**
 * 分页结果
 */
data class PageResult<T>(
    val list: List<T>,
    val total: Long,
    val pageNum: Int,
    val pageSize: Int,
    val totalPages: Int
)

/**
 * 用户
 */
data class User(
    val id: Long,
    val email: String,
    val username: String,
    val avatar: String?,
    @SerializedName("created_at") val createdAt: String?,
    @SerializedName("updated_at") val updatedAt: String?
)

/**
 * 登录响应
 */
data class LoginResponse(
    val token: String,
    val user: User
)

/**
 * 菜谱
 */
data class Recipe(
    @SerializedName("source_recipe_id") val sourceRecipeId: Long? = null,
    @SerializedName("source_recipe_name") val sourceRecipeName: String? = null,
    val id: Long?,
    val name: String,
    val description: String?,
    @SerializedName("cover_image") val coverImage: String?,
    @SerializedName("cooking_time") val cookingTime: Int?,
    val difficulty: Int?,
    val servings: Int?,
    @SerializedName("creator_id") val creatorId: Long?,
    @SerializedName("view_count") val viewCount: Int?,
    @SerializedName("favorite_count") val favoriteCount: Int?,
    @SerializedName("like_count") val likeCount: Int? = null,
    @SerializedName("dislike_count") val dislikeCount: Int?,
    @SerializedName("recently_cooked_count") val recentlyCookedCount: Int?,
    @SerializedName("created_at") val createdAt: String?,
    
    // 权限相关
    val visibility: String? = "group", // public, private, group
    @SerializedName("shared_group_ids") val sharedGroupIds: String? = null, // JSON数组
    @SerializedName("owner_group_id") val ownerGroupId: Long? = null,
    @SerializedName("kitchen_id") val kitchenId: Long? = null,
    val images: List<RecipeImage>? = null,
    
    // 关联数据
    val creator: User?,
    val tags: List<RecipeTag>?,
    val ingredients: List<RecipeIngredient>?,
    val steps: List<CookingStep>?,
    @SerializedName("external_recipes") val externalRecipes: List<ExternalRecipe>?,
    @SerializedName("restaurant_links") val restaurantLinks: List<RestaurantLink>? = null,
    val cooks: List<User>?,
    @SerializedName("is_favorite") val isFavorite: Boolean?,
    @SerializedName("is_liked") val isLiked: Boolean? = null,
    @SerializedName("is_disliked") val isDisliked: Boolean?,
    @SerializedName("can_delete") val canDelete: Boolean = false,
    @SerializedName("summary_text") val summaryText: String? = null,
    @SerializedName("ingredient_preview") val ingredientPreview: String? = null,
    @SerializedName("recommend_reason") val recommendReason: String? = null
)

data class SearchHintChip(
    val label: String = "",
    val query: String = ""
)

/**
 * 菜谱标签
 */
data class RecipeTag(
    val id: Long?,
    @SerializedName("recipe_id") val recipeId: Long?,
    @SerializedName("tag_type") val tagType: String,
    @SerializedName("tag_value") val tagValue: String,
    @SerializedName("display_value") val displayValue: String? = null
) {
    companion object {
        const val TYPE_MEAL_TIME = "meal_time"
        const val TYPE_DISH_TYPE = "dish_type"
        const val TYPE_MAIN_INGREDIENT = "main_ingredient"
        const val TYPE_SPECIAL = "special"
    }
}

/**
 * 库存分类
 */
data class InventoryCategory(
    val id: Long,
    val name: String,
    @SerializedName("parent_id") val parentId: Long?,
    val icon: String?,
    @SerializedName("sort_order") val sortOrder: Int,
    @SerializedName("created_at") val createdAt: String?,
    @SerializedName("updated_at") val updatedAt: String?,
    val children: List<InventoryCategory>? = null // 子分类
)

/**
 * 食材/库存物品
 */
data class Ingredient(
    val id: Long?,
    val name: String,
    val category: String?,
    val unit: String? = null,
    @SerializedName("category_id") val categoryId: Long? = null, // 库存分类ID
    val aliases: String? = null,
    val catalog: Boolean? = null
)

/**
 * 菜谱食材
 */
data class RecipeIngredient(
    val id: Long?,
    @SerializedName("recipe_id") val recipeId: Long?,
    @SerializedName("ingredient_id") val ingredientId: Long?,
    val amount: String?,
    @SerializedName("is_main") val isMain: Boolean?,
    val ingredient: Ingredient?
)

/**
 * 烹饪步骤
 */
data class CookingStep(
    val id: Long?,
    @SerializedName("recipe_id") val recipeId: Long?,
    @SerializedName("step_number") val stepNumber: Int,
    val description: String,
    val image: String?,
    val duration: Int?
)

/**
 * 外链食谱
 */
data class ExternalRecipe(
    val id: Long?,
    @SerializedName("recipe_id") val recipeId: Long?,
    val title: String,
    val url: String,
    val source: String?,
    val thumbnail: String?,  // 缩略图URL
    @SerializedName("added_by") val addedBy: Long?,
    @SerializedName("created_at") val createdAt: String?,
    val notes: String? = null,
    @SerializedName("sort_order") val sortOrder: Int = 0
)

/**
 * 外部饭店/外卖网页链接（仅自己、好友及同群成员可见）
 */
data class RestaurantLink(
    val id: Long? = null,
    @SerializedName("recipe_id") val recipeId: Long? = null,
    val title: String,
    val url: String,
    val source: String? = null,
    @SerializedName("added_by") val addedBy: Long? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    val notes: String? = null,
    @SerializedName("sort_order") val sortOrder: Int = 0
)

/**
 * 冰箱食材
 */
data class FridgeItem(
    @SerializedName("kitchen_id") val kitchenId: Long? = null,
    val id: Long?,
    @SerializedName("user_id") val userId: Long?,
    @SerializedName("ingredient_id") val ingredientId: Long?,
    val amount: String?,
    @SerializedName("purchase_date") val purchaseDate: String?,
    @SerializedName("expiry_date") val expiryDate: String?,
    @SerializedName("storage_location") val storageLocation: String?,
    val status: String?,
    val notes: String?,
    val ingredient: Ingredient?,
    @SerializedName("owner_username") val ownerUsername: String? = null,
    @SerializedName("owner_user_id") val ownerUserId: Long? = null,
    @SerializedName("image_url") val imageUrl: String? = null,
    @SerializedName("category_override_id") val categoryOverrideId: Long? = null,
    @SerializedName("category_override_name") val categoryOverrideName: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    @SerializedName("client_mutation_id") val clientMutationId: String? = null,
    @SerializedName("original_content") val originalContent: Map<String,String>? = null
) {
    companion object {
        const val STATUS_NORMAL = "normal"
        const val STATUS_EXPIRING = "expiring"
        const val STATUS_EXPIRED = "expired"
        const val STATUS_CONSUMED = "consumed"
    }
}

/**
 * 提醒设置
 */
data class ReminderSetting(
    val id: Long?,
    @SerializedName("user_id") val userId: Long?,
    @SerializedName("days_before_expiry") val daysBeforeExpiry: Int,
    @SerializedName("reminder_time") val reminderTime: String?,
    val enabled: Boolean
)

/**
 * 创建菜谱请求
 */
data class CreateRecipeRequest(
    val recipe: Recipe,
    val tags: List<RecipeTag>?,
    val ingredients: List<RecipeIngredient>?,
    val steps: List<CookingStep>?,
    @SerializedName("cook_user_ids") val cookUserIds: List<Long>?,
    @SerializedName("external_recipes") val externalRecipes: List<ExternalRecipe>?,
    @SerializedName("restaurant_links") val restaurantLinks: List<RestaurantLink>? = null
)

/**
 * 解析外部链接请求
 */
data class ParseLinkRequest(
    @SerializedName("pastedText") val pastedText: String
)

/**
 * 好友关系
 */
data class Friendship(
    val id: Long?,
    @SerializedName("user_id") val userId: Long?,
    @SerializedName("friend_id") val friendId: Long?,
    val nickname: String?,
    val status: String?,
    @SerializedName("created_at") val createdAt: String?,
    val friend: User?
)

/** 更新群设置请求。 */
data class GroupUpdateRequest(
    @SerializedName("name") val name: String,
    @SerializedName("description") val description: String? = null,
    @SerializedName("allow_member_preferences") val allowMemberPreferences: Boolean? = null
)

/** 群组。 */
data class GroupChat(
    @SerializedName("last_read_message_id") val lastReadMessageId:Long?=null,
    @SerializedName("manager_id") val managerId: Long? = null,
    val id: Long?,
    val name: String,
    val avatar: String?,
    @SerializedName("creator_id") val creatorId: Long?,
    @SerializedName("member_count") val memberCount: Int?,
    @SerializedName("max_members") val maxMembers: Int?,
    val description: String?,
    @SerializedName("allow_member_preferences") val allowMemberPreferences: Boolean? = null,
    val personal: Boolean = false,
    @SerializedName("created_at") val createdAt: String?,
    @SerializedName("updated_at") val updatedAt: String?,
    val members: List<GroupMember>?,
    @SerializedName("last_message") val lastMessage: Message?,
    @SerializedName("unread_count") val unreadCount: Int?
)

/**
 * 创建群组请求
 */
data class CreateGroupRequest(
    val name: String,
    val description: String?,
    @SerializedName("max_members") val maxMembers: Int?,
    @SerializedName("member_ids") val memberIds: List<Long>?,
    @SerializedName("create_kitchen") val createKitchen: Boolean? = null,
    @SerializedName("kitchen_name") val kitchenName: String? = null
)

/**
 * 群组成员
 */
data class GroupMember(
    val id: Long?,
    @SerializedName("group_id") val groupId: Long?,
    @SerializedName("user_id") val userId: Long?,
    val role: String?,
    val nickname: String?,
    @SerializedName("joined_at") val joinedAt: String?,
    val user: User?
) {
    companion object {
        const val ROLE_MANAGER = "manager"  // 群管理员（有且只有1个）
        const val ROLE_MEMBER = "member"    // 普通成员
    }
}

/**
 * 消息
 */
data class Message(
    val translation: ChatTranslation? = null,
    val localError: String? = null,
    @SerializedName("client_message_id") val clientMessageId: String? = null,
    val id: Long?,
    @SerializedName("group_id") val groupId: Long?,
    @SerializedName("sender_id") val senderId: Long?,
    val content: String,
    @SerializedName("message_type") val messageType: String?,
    @SerializedName("created_at") val createdAt: String?,
    val recalled: Boolean = false,
    @SerializedName("recalled_at") val recalledAt: String? = null,
    val sender: User?
) {
    val isRecalled get() = recalled || recalledAt != null
    companion object {
        const val TYPE_TEXT = "text"
        const val TYPE_IMAGE = "image"
        const val TYPE_SYSTEM = "system"
    }
}


data class Kitchen(val id: Long? = null, @SerializedName("group_id") val groupId: Long? = null,
    val name: String, @SerializedName("group_name") val groupName: String? = null)
data class RecipeImage(val url: String, val category: String = "screenshot", val caption: String? = null, val position: Int = 0)

data class MealDish(
    @SerializedName("recipe_id") val recipeId:Long?=null,
    val name:String,
    val ingredients:List<String>?=null,
    val cooked:Boolean=false,
    @SerializedName("cooked_at") val cookedAt:String?=null,
    @SerializedName("added_by") val addedBy:Long?=null,
    @SerializedName("added_by_name") val addedByName:String?=null,
    @SerializedName("added_after_prep") val addedAfterPrep:Boolean=false
)
data class ShoppingItem(val name:String,val done:Boolean=false)
data class MealArrangement(
    val id:Long?=null,
    @SerializedName("owner_id") val ownerId:Long?=null,
    @SerializedName("kitchen_id") val kitchenId:Long?,
    val kind:String="order",
    val title:String="",
    @SerializedName("meal_date") val mealDate:String?=null,
    val meal:String?=null,
    @SerializedName("ink_color") val inkColor:String?=null,
    @SerializedName("responder_id") val responderId:Long?=null,
    @SerializedName("responder_name") val responderName:String?=null,
    @SerializedName("personal_kitchen") val personalKitchen:Boolean?=null,
    @SerializedName("merge_only") val mergeOnly:Boolean?=null,
    val dishes:List<MealDish> = emptyList(),
    val shopping:List<ShoppingItem> = emptyList(),
    @SerializedName("source_id") val sourceId:Long?=null,
    val revision:Int?=null
)

data class KitchenMemo(
 @SerializedName("kitchen_id") val kitchenId:Long?=null,
 val content:String="",
 @SerializedName("spans_json") val spansJson:String="[]",
 @SerializedName("pen_key") val penKey:String="charcoal",
 @SerializedName("updated_at") val updatedAt:String?=null
)

data class PublicMealShare(val token:String,val path:String)
data class PublicStapleShare(val token:String,val path:String)
data class PublicPreferenceShare(val token:String,val path:String)
data class PublicRecipeShare(val token:String,val path:String)
data class PreferenceShareRequest(val ids:List<Long>)
data class TrashEntry(
    val type:String,
    val id:String,
    val title:String,
    val subtitle:String="",
    @SerializedName("image_url") val imageUrl:String?=null,
    @SerializedName("deleted_at") val deletedAt:String?=null)

/** 个人口味偏好；ingredientName 为空时是纯文字备注。 */
data class UserPreference(
    val id:Long?=null,
    val kind:String="LIKE",
    @SerializedName("ingredient_id") val ingredientId:Long?=null,
    @SerializedName("ingredient_name") val ingredientName:String="",
    val note:String="",
    @SerializedName("recipe_id") val recipeId:Long?=null,
    @SerializedName("recipe_name") val recipeName:String="",
    @SerializedName("author_id") val authorId:Long?=null,
    @SerializedName("author_name") val authorName:String="",
    @SerializedName("group_id") val groupId:Long?=null,
    @SerializedName("group_name") val groupName:String="",
    @SerializedName("can_edit") val canEdit:Boolean=false,
    @SerializedName("created_at") val createdAt:String?=null
)
data class PreferenceRequest(
    val kind:String,
    @SerializedName("ingredient_id") val ingredientId:Long?=null,
    @SerializedName("ingredient_name") val ingredientName:String="",
    val note:String="",
    @SerializedName("recipe_id") val recipeId:Long?=null
)
data class SharedPreferenceUser(val id:Long,val username:String,val avatar:String?=null)
data class SharedGroup(val id:Long, val name:String)
data class SharedPreferenceProfile(
    val user:SharedPreferenceUser,
    val preferences:List<UserPreference> = emptyList(),
    @SerializedName("shared_groups") val sharedGroups:List<SharedGroup> = emptyList(),
    val reactions:SharedReactions = SharedReactions(),
    val tags:List<SharedTag> = emptyList()
)
data class SharedTag(
    val id:Long,
    @SerializedName("group_id") val groupId:Long,
    @SerializedName("group_name") val groupName:String="",
    @SerializedName("target_user_id") val targetUserId:Long,
    @SerializedName("author_id") val authorId:Long,
    @SerializedName("author_name") val authorName:String="",
    val text:String,
    @SerializedName("created_at") val createdAt:String?=null,
    @SerializedName("can_delete") val canDelete:Boolean=false
)
data class SharedReactionRecipe(
    val id:Long,
    val name:String="",
    @SerializedName("cover_image") val coverImage:String?=null,
    val reaction:String="FAVORITE"
)
data class SharedReactions(
    val favorites:List<SharedReactionRecipe> = emptyList(),
    val disliked:List<SharedReactionRecipe> = emptyList(),
    val liked:List<SharedReactionRecipe> = emptyList()
)
data class GroupLikeMember(
    val id:Long,
    val username:String="",
    val avatar:String?=null,
    val nickname:String?=null,
    @SerializedName("like_count") val likeCount:Long=0,
    val liked:Boolean=false
) {
    val displayName:String get()=nickname?.takeIf{it.isNotBlank()} ?: username
}
data class ProfileExtras(
    val reactions:SharedReactions = SharedReactions(),
    val tags:List<SharedTag> = emptyList(),
    val groups:List<SharedGroup> = emptyList()
)
data class TagRequest(
    @SerializedName("group_id") val groupId:Long,
    @SerializedName("target_user_id") val targetUserId:Long,
    val text:String
)
data class SharedRecipePreference(
    val id:Long,
    @SerializedName("user_id") val userId:Long,
    val username:String="",
    val avatar:String?=null,
    val kind:String="LIKE",
    @SerializedName("ingredient_id") val ingredientId:Long?=null,
    @SerializedName("ingredient_name") val ingredientName:String="",
    val note:String="",
    @SerializedName("recipe_id") val recipeId:Long?=null,
    @SerializedName("recipe_name") val recipeName:String="",
    @SerializedName("author_id") val authorId:Long?=null,
    @SerializedName("author_name") val authorName:String="",
    @SerializedName("group_id") val groupId:Long?=null,
    @SerializedName("group_name") val groupName:String="",
    @SerializedName("can_edit") val canEdit:Boolean=false,
    @SerializedName("created_at") val createdAt:String?=null
)
data class CookingRecord(
    val id:Long?=null,
    @SerializedName("cooked_at") val cookedAt:String,
    val notes:String,
    val images:String="[]",
    @SerializedName("recipe_id") val recipeId:Long?=null,
    @SerializedName("recipe_name") val recipeName:String?=null,
    @SerializedName("recipe_cover") val recipeCover:String?=null)


data class ChatTranslationRequest(@SerializedName("group_id") val groupId: Long, val ids: List<Long>)
data class ChatTranslation(val status: String, val text: String?, val language: String)

data class TagOption(val value: String, val name: String)
data class CuisineOption(val value: String, val name: String, val children: List<CuisineOption> = emptyList(), val aliases: List<String> = emptyList())


data class FriendSearchUser(val id:Long,val username:String,val avatar:String?,val relationship:String="none")
data class FriendInvitation(val id:Long,@SerializedName("sender_id") val senderId:Long,@SerializedName("recipient_id") val recipientId:Long,val username:String,val avatar:String?)

// Receipt drafts stay editable until one atomic, idempotent inventory import.
data class ReceiptItem(val name: String?, val quantity: String?, val storage: String?, @SerializedName("estimated_days") val estimatedDays: Int?, @SerializedName("ingredient_id") val ingredientId: Long? = null, @SerializedName("expiry_date") val expiryDate: String? = null)
data class ReceiptTextRequest(@SerializedName("kitchen_id") val kitchenId: Long, val text: String, val mode: String = "receipt")
data class ReceiptImportRequest(@SerializedName("request_id") val requestId: String, @SerializedName("kitchen_id") val kitchenId: Long, val items: List<ReceiptItem>)

/**
 * 菜谱评论
 */
data class RecipeComment(
    val id: Long? = null,
    @SerializedName("recipe_id") val recipeId: Long? = null,
    val content: String = "",
    @SerializedName("created_at") val createdAt: String? = null,
    val user: User? = null
)


data class StaplePurchaseLink(
    val title: String = "",
    val url: String = "",
    val source: String? = null,
    val notes: String? = null
)

data class KitchenStaple(
    val id: Long? = null,
    @SerializedName("kitchen_id") val kitchenId: Long?,
    val name: String = "",
    val brand: String = "",
    val notes: String = "",
    @SerializedName("ingredient_id") val ingredientId: Long? = null,
    val images: List<String> = emptyList(),
    val editable: Boolean = true,
    @SerializedName("purchase_links") val purchaseLinks: List<StaplePurchaseLink>? = null
)
data class StapleMatch(val id:Long,@SerializedName("ingredient_id") val ingredientId:Long?=null,val name:String="",val brand:String="",val image:String?=null)

/** 成就徽章 */
data class AchievementItem(
    val code:String="", val icon:String="", val title:String="", val titleEn:String="",
    val desc:String="", val descEn:String="", val target:Int=1, val progress:Int=0,
    val unlocked:Boolean=false, val color:String="#F2A93B", val unlockedAt:String?=null
)
data class GroupNicknameRequest(
    val nickname: String,
    @SerializedName("user_id") val userId: Long? = null
)

data class DraftDishAck(
    @SerializedName("recipeId") val recipeId: Long? = null,
    val name: String? = null,
    val created: Boolean = false
)

data class MediaTrashItem(
    val category: String? = null,
    val filename: String = "",
    @SerializedName("purged_at") val purgedAt: String? = null
)

data class AchievementsSeenRequest(val codes: List<String>)

data class LikeForRequest(
    @SerializedName("user_id") val userId: Long,
    val liked: Boolean
)

data class RecipeUserShareAck(
    val ok: Boolean = false,
    @SerializedName("recipe_id") val recipeId: Long? = null,
    @SerializedName("to_user") val toUser: Long? = null
)

data class AchievementsOverview(
    val total:Int=0, val unlockedCount:Int=0,
    val items:List<AchievementItem> = emptyList(), val newUnlocks:List<String> = emptyList()
)


// ---------- 批量导入 ----------
data class ImportResult(
    @SerializedName("batch_id") val batchId:String?=null,
    val format:String?=null,
    val total:Int=0,
    val imported:Int=0,
    val skipped:Int=0,
    val failed:Int=0,
    val items:List<ImportItem> = emptyList()
)
data class ImportItem(
    @SerializedName("history_id") val historyId:Long?=null,
    val name:String="",
    val status:String="",
    @SerializedName("recipe_id") val recipeId:Long?=null,
    val error:String?=null
)
data class ImportHistoryRow(
    val id:Long,
    @SerializedName("batch_id") val batchId:String?=null,
    val format:String?=null,
    @SerializedName("source_name") val sourceName:String?=null,
    @SerializedName("original_recipe_id") val originalRecipeId:Long?=null,
    @SerializedName("recipe_id") val recipeId:Long?=null,
    val name:String="",
    val status:String="",
    val error:String?=null,
    @SerializedName("created_at") val createdAt:String?=null,
    @SerializedName("cover_image") val coverImage:String?=null,
    val description:String?=null
)
data class ImportBatchSummary(
    @SerializedName("batch_id") val batchId:String="",
    @SerializedName("source_name") val sourceName:String?=null,
    @SerializedName("kitchen_id") val kitchenId:Long?=null,
    @SerializedName("kitchen_name") val kitchenName:String?=null,
    @SerializedName("created_at") val createdAt:String?=null,
    @SerializedName("total_count") val totalCount:Int=0,
    @SerializedName("imported_count") val importedCount:Int=0,
    @SerializedName("active_recipe_count") val activeRecipeCount:Int=0,
    @SerializedName("unreviewed_count") val unreviewedCount:Int=0,
    @SerializedName("skipped_count") val skippedCount:Int=0,
    @SerializedName("failed_count") val failedCount:Int=0,
    @SerializedName("sample_names") val sampleNames:String?=null
)
data class ImportBatchDetail(
    val summary:ImportBatchSummary,
    val items:List<ImportHistoryRow> = emptyList()
)
data class DeleteImportBatchResult(
    @SerializedName("batch_id") val batchId:String?=null,
    @SerializedName("deleted_recipes") val deletedRecipes:Int=0,
    @SerializedName("deleted_records") val deletedRecords:Int=0,
    @SerializedName("recipe_ids") val recipeIds:List<Long> = emptyList()
)

// ---------- AI Agent 菜谱整理 & 用户级 Token/费用统计 & 批量操作 ----------
data class AiParseRecipeRequest(val text: String)

data class AiParsedIngredient(
    val name: String = "",
    val amount: String? = null,
    @SerializedName("is_main") val isMain: Boolean? = null
)

data class AiParsedStep(
    val description: String = "",
    val duration: Int? = null
)

data class AiParsedLink(
    val title: String? = null,
    val url: String = "",
    val notes: String? = null
)

data class AiUsageInfo(
    @SerializedName("prompt_tokens") val promptTokens: Int = 0,
    @SerializedName("completion_tokens") val completionTokens: Int = 0,
    @SerializedName("total_tokens") val totalTokens: Int = 0,
    @SerializedName("estimated_cost") val estimatedCost: Double = 0.0,
    val currency: String = "CNY",
    val model: String? = null
)

data class AiParsedRecipeDraft(
    val name: String = "",
    val notes: String? = null,
    @SerializedName("cooking_time") val cookingTime: Int? = null,
    val difficulty: Int? = null,
    val servings: Int? = null,
    val ingredients: List<AiParsedIngredient> = emptyList(),
    val steps: List<AiParsedStep> = emptyList(),
    val tags: Map<String, List<String>> = emptyMap(),
    @SerializedName("external_recipes") val externalRecipes: List<AiParsedLink> = emptyList(),
    @SerializedName("restaurant_links") val restaurantLinks: List<AiParsedLink> = emptyList(),
    val usage: AiUsageInfo? = null
)

data class AiFeatureUsage(
    val feature: String = "",
    val calls: Long = 0,
    @SerializedName("prompt_tokens") val promptTokens: Long = 0,
    @SerializedName("completion_tokens") val completionTokens: Long = 0,
    @SerializedName("total_tokens") val totalTokens: Long = 0,
    @SerializedName("estimated_cost") val estimatedCost: Double = 0.0
)

data class AiRecentUsageRow(
    val id: Long = 0,
    val feature: String = "",
    val model: String = "",
    @SerializedName("prompt_tokens") val promptTokens: Int = 0,
    @SerializedName("completion_tokens") val completionTokens: Int = 0,
    @SerializedName("total_tokens") val totalTokens: Int = 0,
    @SerializedName("estimated_cost") val estimatedCost: Double = 0.0,
    val currency: String = "CNY",
    @SerializedName("latency_ms") val latencyMs: Int = 0,
    @SerializedName("created_at") val createdAt: String? = null
)

data class MyAiUsageOverview(
    @SerializedName("total_calls") val totalCalls: Long = 0,
    @SerializedName("prompt_tokens") val promptTokens: Long = 0,
    @SerializedName("completion_tokens") val completionTokens: Long = 0,
    @SerializedName("total_tokens") val totalTokens: Long = 0,
    @SerializedName("total_cost") val totalCost: Double = 0.0,
    @SerializedName("month_tokens") val monthTokens: Long = 0,
    @SerializedName("month_cost") val monthCost: Double = 0.0,
    @SerializedName("today_calls") val todayCalls: Long = 0,
    @SerializedName("today_vision_calls") val todayVisionCalls: Long = 0,
    @SerializedName("today_tokens") val todayTokens: Long = 0,
    @SerializedName("daily_call_limit") val dailyCallLimit: Int = 8,
    @SerializedName("daily_vision_limit") val dailyVisionLimit: Int = 3,
    @SerializedName("daily_token_limit") val dailyTokenLimit: Int = 50000,
    val currency: String = "CNY",
    @SerializedName("by_feature") val byFeature: List<AiFeatureUsage> = emptyList(),
    val recent: List<AiRecentUsageRow> = emptyList()
)

data class FeedbackSubmitRequest(
    val category: String = "bug",
    val content: String,
    val images: List<String> = emptyList(),
    val contact: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null
)

data class FeedbackItem(
    val id: Long = 0,
    val category: String = "bug",
    val content: String = "",
    val images: List<String> = emptyList(),
    val contact: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    val status: String = "open",
    @SerializedName("admin_reply") val adminReply: String? = null,
    @SerializedName("created_at") val createdAt: String? = null
)

data class SimilarRecipeCandidate(
    val id: Long = 0,
    val name: String = "",
    @SerializedName("cover_image") val coverImage: String? = null,
    val relation: String = "public", // mine | family | public
    @SerializedName("creator_name") val creatorName: String? = null,
    @SerializedName("cooking_time") val cookingTime: Int? = null,
    @SerializedName("step_count") val stepCount: Int = 0,
    @SerializedName("ingredient_preview") val ingredientPreview: String? = null
)

data class BatchRecipeActionRequest(
    @SerializedName("recipe_ids") val recipeIds: List<Long>,
    val action: String,
    @SerializedName("target_user_ids") val targetUserIds: List<Long>? = null,
    val value: Boolean = true
)
