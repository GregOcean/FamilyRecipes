package com.familyrecipes.android.data.remote

import com.familyrecipes.android.data.model.*
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

/**
 * API接口定义
 */
interface ApiService {
    @DELETE("/api/friends/invitations/{recipient}")
    suspend fun cancelFriendInvitation(@Path("recipient") recipient:Long):Response<ApiResponse<Unit>>

    @POST("/api/fridge/ingredients/resolve")
    suspend fun resolveIngredientEntries(@Body request:IngredientEntriesRequest):Response<ApiResponse<List<IngredientResolution>>>
    @POST("/api/fridge/ingredients/estimate")
    suspend fun estimateIngredient(@Body request:IngredientEstimateRequest):Response<ApiResponse<IngredientEstimate>>
    @POST("/api/groups/{groupId}/transfer")
    suspend fun transferGroup(@Path("groupId") groupId:Long,@Body request:Map<String,Long>):Response<ApiResponse<Unit>>
    @GET("/api/messages/history")
    suspend fun messageHistory(@Query("groupId") groupId:Long,@Query("beforeId") beforeId:Long=Long.MAX_VALUE,@Query("limit") limit:Int=50):Response<ApiResponse<List<Message>>>

    @Streaming @GET("/api/backup/export") suspend fun exportBackup():ResponseBody

    @PUT("/api/auth/password") suspend fun changePassword(@Body body:Map<String,String>):Response<ApiResponse<Map<String,String>>>

    @POST("/api/auth/password-reset-code") suspend fun sendPasswordResetCode(@Body body:Map<String,String>):Response<ApiResponse<Map<String,Int>>>
    @POST("/api/auth/password-reset") suspend fun resetPassword(@Body body:Map<String,String>):Response<ApiResponse<Unit>>

    @GET("/api/config/catalog-summary") suspend fun catalogSummary():Response<ApiResponse<Map<String,Long>>>

    @GET("/api/notifications/favorites") suspend fun favoriteNotifications(@Query("beforeId") beforeId:Long=Long.MAX_VALUE):Response<ApiResponse<FavoriteNotificationPage>>
    @POST("/api/notifications/favorites/read") suspend fun readFavoriteNotifications(@Body body:Map<String,Long>):Response<ApiResponse<Unit>>

    @GET("/api/notifications/tags") suspend fun tagNotifications(@Query("beforeId") beforeId:Long=Long.MAX_VALUE):Response<ApiResponse<TagNotificationPage>>
    @POST("/api/notifications/tags/read") suspend fun readTagNotifications(@Body body:Map<String,Long>):Response<ApiResponse<Unit>>

    @PUT("/api/recipes/{id}/external-links/{linkId}/note")
    suspend fun updateExternalLinkNote(@Path("id") id:Long,@Path("linkId") linkId:Long,@Body body:Map<String,String>):Response<ApiResponse<Unit>>

    @PUT("/api/recipes/{id}/restaurant-links/{linkId}/note")
    suspend fun updateRestaurantLinkNote(@Path("id") id:Long,@Path("linkId") linkId:Long,@Body body:Map<String,String>):Response<ApiResponse<Unit>>

    @Multipart
    @POST("/api/receipts/recognize")
    suspend fun recognizeReceipt(@Query("kitchenId") kitchenId: Long, @Part image: okhttp3.MultipartBody.Part, @Query("mode") mode:String="receipt"): Response<ApiResponse<List<ReceiptItem>>>
    @POST("/api/receipts/recognize-text")
    suspend fun recognizeReceiptText(@Body request: ReceiptTextRequest): Response<ApiResponse<List<ReceiptItem>>>
    @POST("/api/receipts/import")
    suspend fun importReceipt(@Body request: ReceiptImportRequest): Response<ApiResponse<Int>>

    @GET("/api/catalog/sources")
    suspend fun contentSources(@Query("afterId") afterId: Long): Response<ApiResponse<List<com.google.gson.JsonObject>>>

    @POST("/api/messages/translations")
    suspend fun chatTranslations(@Body request: ChatTranslationRequest): Response<ApiResponse<Map<String, ChatTranslation>>>

    @GET("/api/recipes/browse") suspend fun browseRecipes(@Query("kitchenId") kitchenId:Long?,@Query("scope") scope:String="discovery",@Query("origin") origin:String="all",@Query("keyword") keyword:String="",@Query("taste") taste:String="",@Query("minutes") minutes:Int?=null,@Query("missing") missing:Int?=null,@Query("known") known:Boolean=false,@Query("seed") seed:String="0",@Query("page") page:Int=1,@Query("cuisine") cuisine:String="",@Query("sources") sources:String="",@Query("tastes") tastes:String="",@Query("cuisines") cuisines:String="",@Query("times") times:String="",@Query("stocks") stocks:String="", @Query("likedByUserId") likedByUserId:Long?=null, @Query("scene") scene:String="", @Query("likedByUserIds") likedByUserIds:String="", @Query("likeMatchMode") likeMatchMode:String="any"):Response<ApiResponse<PageResult<Recipe>>>
    @GET("/api/recipes/search-hints") suspend fun recipeSearchHints(@Query("kitchenId") kitchenId:Long?):Response<ApiResponse<List<SearchHintChip>>>
    @POST("/api/recipes/{id}/adapt") suspend fun adaptRecipe(@Path("id") id:Long,@Body body:Map<String,Long>):Response<ApiResponse<Recipe>>
    @PUT("/api/recipes/{id}/known") suspend fun setKnown(@Path("id") id:Long,@Body body:Map<String,Boolean>):Response<ApiResponse<Unit>>
    @GET("/api/recipes/{id}/records") suspend fun cookingRecords(@Path("id") id:Long):Response<ApiResponse<List<CookingRecord>>>
    @GET("/api/cooking-records") suspend fun allCookingRecords(@Query("recipe_id") recipeId:Long?=null):Response<ApiResponse<List<CookingRecord>>>
    @POST("/api/recipes/{id}/records") suspend fun saveCookingRecord(@Path("id") id:Long,@Body record:CookingRecord):Response<ApiResponse<Unit>>
    @POST("/api/fridge/items/{id}/status") suspend fun changeStockStatus(@Path("id") id:Long,@Body body:Map<String,String>):Response<ApiResponse<Unit>>
    @GET("/api/staples") suspend fun staples(@Query("kitchenId") kitchen:Long):Response<ApiResponse<List<KitchenStaple>>>
    @GET("/api/staples/matches") suspend fun matchStaples(@Query("kitchenId") kitchen:Long,@Query("ingredientIds") ingredientIds:List<Long>):Response<ApiResponse<List<StapleMatch>>>
    @GET("/api/staples/{id}") suspend fun staple(@Path("id") id:Long):Response<ApiResponse<KitchenStaple>>
    @POST("/api/staples") suspend fun saveStaple(@Body item:KitchenStaple):Response<ApiResponse<KitchenStaple>>
    @DELETE("/api/staples/{id}") suspend fun deleteStaple(@Path("id") id:Long):Response<ApiResponse<Unit>>
    @POST("/api/staples/{id}/copy") suspend fun copyStaple(@Path("id") id:Long,@Query("kitchenId") kitchen:Long):Response<ApiResponse<KitchenStaple>>
    @POST("/api/staples/{id}/share") suspend fun shareStaple(@Path("id") id:Long,@Body body:ChatShareRequest):Response<ApiResponse<Message>>
    @POST("/api/staples/{id}/stock") suspend fun stockStaple(@Path("id") id:Long,@Body item:FridgeItem):Response<ApiResponse<FridgeItem>>
    @POST("/api/staples/{id}/public-share") suspend fun publicShareStaple(@Path("id") id:Long):Response<ApiResponse<PublicStapleShare>>
    @GET("/api/meals") suspend fun meals(@Query("kitchenId") kitchenId:Long):Response<ApiResponse<List<MealArrangement>>>
    @POST("/api/meals/{id}/dishes/{index}/cooked") suspend fun markDishCooked(@Path("id") id:Long,
        @Path("index") index:Int, @Body body:Map<String,Boolean>):Response<ApiResponse<MealArrangement>>
    @POST("/api/meals/{id}/complete") suspend fun completeMeal(@Path("id") id:Long,
        @Body body:Map<String,Boolean>):Response<ApiResponse<MealArrangement>>
    @POST("/api/meals/{id}/dishes/{index}/recipe") suspend fun draftDishRecipe(@Path("id") id:Long,
        @Path("index") index:Int):Response<ApiResponse<DraftDishAck>>
    @GET("/api/achievements") suspend fun achievements():Response<ApiResponse<AchievementsOverview>>
    @POST("/api/achievements/seen") suspend fun markAchievementsSeen(@Body body:AchievementsSeenRequest):Response<ApiResponse<Unit>>
    @GET("/api/meals/{id}") suspend fun meal(@Path("id") id:Long, @Header("X-Content-Original") original:Boolean = true):Response<ApiResponse<MealArrangement>>
    @POST("/api/meals") suspend fun saveMeal(@Body meal:MealArrangement):Response<ApiResponse<MealArrangement>>
    @POST("/api/meals/{id}/claim-prep") suspend fun claimMealPrep(@Path("id") id:Long):Response<ApiResponse<MealArrangement>>
    @DELETE("/api/meals/{id}") suspend fun deleteMeal(@Path("id") id:Long):Response<ApiResponse<Map<String,Any>>>
    @POST("/api/meals/{id}/share") suspend fun shareMeal(@Path("id") id:Long,@Body body:ChatShareRequest):Response<ApiResponse<Message>>
    @POST("/api/meals/{id}/public-share") suspend fun publicShareMeal(@Path("id") id:Long):Response<ApiResponse<PublicMealShare>>
    @GET("/api/preferences") suspend fun preferences():Response<ApiResponse<List<UserPreference>>>
    @GET("/api/preferences/shared/{userId}") suspend fun sharedPreferences(@Path("userId") userId:Long):Response<ApiResponse<SharedPreferenceProfile>>
    @GET("/api/preferences/member/{userId}") suspend fun memberPreferences(@Path("userId") userId:Long,@Query("groupId") groupId:Long):Response<ApiResponse<List<UserPreference>>>
    @POST("/api/preferences/member/{userId}") suspend fun saveMemberPreference(@Path("userId") userId:Long,@Query("groupId") groupId:Long,@Body body:PreferenceRequest):Response<ApiResponse<UserPreference>>
    @PUT("/api/preferences/member/{userId}/{id}") suspend fun updateMemberPreference(@Path("userId") userId:Long,@Path("id") id:Long,@Query("groupId") groupId:Long,@Body body:PreferenceRequest):Response<ApiResponse<UserPreference>>
    @DELETE("/api/preferences/member/{userId}/{id}") suspend fun deleteMemberPreference(@Path("userId") userId:Long,@Path("id") id:Long,@Query("groupId") groupId:Long):Response<ApiResponse<Unit>>
    @GET("/api/preferences/extras") suspend fun profileExtras():Response<ApiResponse<ProfileExtras>>
    @POST("/api/preferences/tags") suspend fun addUserTag(@Body body:TagRequest):Response<ApiResponse<SharedTag>>
    @DELETE("/api/preferences/tags/{id}") suspend fun deleteUserTag(@Path("id") id:Long):Response<ApiResponse<Unit>>
    @GET("/api/preferences/recipe/{recipeId}") suspend fun recipePreferences(@Path("recipeId") recipeId:Long):Response<ApiResponse<List<SharedRecipePreference>>>
    @POST("/api/preferences") suspend fun savePreference(@Body body:PreferenceRequest):Response<ApiResponse<UserPreference>>
    @PUT("/api/preferences/{id}") suspend fun updatePreference(@Path("id") id:Long,@Body body:PreferenceRequest):Response<ApiResponse<UserPreference>>
    @DELETE("/api/preferences/{id}") suspend fun deletePreference(@Path("id") id:Long):Response<ApiResponse<Unit>>
    @POST("/api/preferences/public-share") suspend fun sharePreferences(@Body body:PreferenceShareRequest):Response<ApiResponse<PublicPreferenceShare>>


    @POST("/api/auth/registration-code")
    suspend fun sendRegistrationCode(@Body request: Map<String,String>): Response<ApiResponse<Map<String,Int>>>

    // ========== 认证相关 ==========
    @POST("/api/auth/register")
    suspend fun register(@Body request: Map<String, String>): Response<ApiResponse<User>>

    @POST("/api/auth/login")
    suspend fun login(@Body request: Map<String, String>): Response<ApiResponse<LoginResponse>>

    @GET("/api/auth/me")
    suspend fun getCurrentUser(): Response<ApiResponse<User>>

    @PUT("/api/auth/profile")
    suspend fun updateProfile(@Body request: Map<String, String>): Response<ApiResponse<User>>
    
    // ========== 配置相关 ==========
    @GET("/api/config/all")
    suspend fun getAllConfigs(): Response<ApiResponse<AllConfigsResponse>>
    
    @GET("/api/config/ingredients")
    suspend fun getConfigIngredients(): Response<ApiResponse<List<ConfigIngredient>>>
    
    @GET("/api/config/storage-locations")
    suspend fun getConfigStorageLocations(): Response<ApiResponse<List<ConfigStorageLocation>>>
    
    @GET("/api/config/categories")
    suspend fun getConfigCategories(): Response<ApiResponse<List<ConfigCategory>>>
    
    @GET("/api/config/texts")
    suspend fun getConfigTexts(): Response<ApiResponse<Map<String, String>>>

    // ========== 菜谱相关 ==========
    @POST("/api/recipes")
    suspend fun createRecipe(@Body request: CreateRecipeRequest): Response<ApiResponse<Recipe>>

    @PUT("/api/recipes/{id}")
    suspend fun updateRecipe(
        @Path("id") id: Long,
        @Body request: CreateRecipeRequest
    ): Response<ApiResponse<Recipe>>

    @DELETE("/api/recipes/{id}")
    suspend fun deleteRecipe(@Path("id") id: Long): Response<ApiResponse<Unit>>

    @POST("/api/recipes/{id}/public-share")
    suspend fun publicShareRecipe(@Path("id") id:Long):Response<ApiResponse<PublicRecipeShare>>
    @GET("/api/recipes/{id}")
    suspend fun getRecipeDetail(@Path("id") id: Long, @Header("X-Content-Original") original: Boolean = false): Response<ApiResponse<Recipe>>

    // ========== 菜谱评论 ==========
    @GET("/api/recipes/{recipeId}/comments")
    suspend fun getComments(@Path("recipeId") recipeId: Long): Response<ApiResponse<List<RecipeComment>>>

    @POST("/api/recipes/{recipeId}/comments")
    suspend fun addComment(@Path("recipeId") recipeId: Long, @Body request: Map<String, String>): Response<ApiResponse<RecipeComment>>

    @DELETE("/api/recipes/{recipeId}/comments/{commentId}")
    suspend fun deleteComment(@Path("recipeId") recipeId: Long, @Path("commentId") commentId: Long): Response<ApiResponse<Unit>>

    @GET("/api/recipes/search")
    suspend fun searchRecipes(
        @Query("kitchenId") kitchenId: Long? = null,
        @Query("keyword") keyword: String? = null,
        @Query("tagType") tagType: String? = null,
        @Query("tagValue") tagValue: String? = null,
        @Query("ingredientIds") ingredientIds: List<Long>? = null,
        @Query("creatorId") creatorId: Long? = null,
        @Query("creatorUsername") creatorUsername: String? = null,
        @Query("orderBy") orderBy: String? = null,
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<PageResult<Recipe>>>

    @GET("/api/recipes/my-created")
    suspend fun getMyCreatedRecipes(
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<PageResult<Recipe>>>

    @GET("/api/recipes/my-favorites")
    suspend fun getMyFavorites(
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<PageResult<Recipe>>>

    @POST("/api/recipes/{id}/favorite")
    suspend fun toggleFavorite(@Path("id") id: Long): Response<ApiResponse<Boolean>>

    @POST("/api/recipes/{id}/like")
    suspend fun toggleLike(@Path("id") id: Long): Response<ApiResponse<Boolean>>

    @GET("/api/recipes/my-likes")
    suspend fun getMyLikes(
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 50
    ): Response<ApiResponse<PageResult<Recipe>>>

    @GET("/api/recipes/group-likes")
    suspend fun groupLikeMembers(
        @Query("kitchenId") kitchenId: Long? = com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId
    ): Response<ApiResponse<List<GroupLikeMember>>>
    
    @POST("/api/recipes/{id}/dislike")
    suspend fun toggleDislike(@Path("id") id: Long): Response<ApiResponse<Boolean>>

    @POST("/api/recipes/{id}/external-links")
    suspend fun addExternalRecipe(
        @Path("id") id: Long,
        @Body externalRecipe: ExternalRecipe
    ): Response<ApiResponse<Unit>>
    
    /**
     * 智能解析外部链接（由后端处理）
     */
    @POST("/api/recipes/parse-external-link")
    suspend fun parseExternalLink(
        @Body request: ParseLinkRequest
    ): Response<ApiResponse<ExternalRecipe>>

    @POST("/api/recipes/{id}/cook")
    suspend fun recordCooking(@Path("id") id: Long): Response<ApiResponse<Unit>>

    @GET("/api/recipes/recently-cooked")
    suspend fun getRecentlyCooked(@Query("limit") limit: Int = 10): Response<ApiResponse<List<Recipe>>>

    @GET("/api/recipes/cuisines/tree")
    suspend fun getCuisineTree(): Response<ApiResponse<List<CuisineOption>>>

    @GET("/api/recipes/tags/{tagType}/options")
    suspend fun getTagOptions(@Path("tagType") tagType: String): Response<ApiResponse<List<TagOption>>>

    @GET("/api/recipes/tags/{tagType}")
    suspend fun getTagValues(@Path("tagType") tagType: String): Response<ApiResponse<List<String>>>

    // ========== 冰箱相关 ==========
    @POST("/api/fridge/items")
    suspend fun addFridgeItem(@Body item: FridgeItem): Response<ApiResponse<FridgeItem>>

    @PUT("/api/fridge/items/{id}")
    suspend fun updateFridgeItem(
        @Path("id") id: Long,
        @Body item: FridgeItem
    ): Response<ApiResponse<FridgeItem>>

    @POST("/api/fridge/items/{id}/consume")
    suspend fun markAsConsumed(@Path("id") id: Long): Response<ApiResponse<Unit>>

    @DELETE("/api/fridge/items/{id}")
    suspend fun deleteFridgeItem(@Path("id") id: Long): Response<ApiResponse<Unit>>

    @GET("/api/fridge/items")
    suspend fun getFridgeItems(@Query("kitchenId") kitchenId: Long? = com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId, @Header("X-Content-Original") original:Boolean = false): Response<ApiResponse<List<FridgeItem>>>
    
    @GET("/api/fridge/items/consumed")
    suspend fun getConsumedItems(@Query("kitchenId") kitchenId: Long? = com.familyrecipes.android.data.local.PreferenceManager.currentKitchenId, @Header("X-Content-Original") original:Boolean = false): Response<ApiResponse<List<FridgeItem>>>

    @GET("/api/fridge/items/expiring")
    suspend fun getExpiringItems(): Response<ApiResponse<List<FridgeItem>>>

    @GET("/api/fridge/reminder-settings")
    suspend fun getReminderSetting(): Response<ApiResponse<ReminderSetting>>

    @PUT("/api/fridge/reminder-settings")
    suspend fun updateReminderSetting(@Body setting: ReminderSetting): Response<ApiResponse<Unit>>

    // ========== 食材相关 ==========
    @GET("/api/fridge/ingredients/search")
    suspend fun searchIngredients(@Query("keyword") keyword: String): Response<ApiResponse<List<Ingredient>>>

    @GET("/api/fridge/ingredients/{id}")
    suspend fun getIngredient(@Path("id") id: Long): Response<ApiResponse<Ingredient>>

    @GET("/api/fridge/ingredients/preview")
    suspend fun previewIngredient(@Query("name") name: String): Response<ApiResponse<Ingredient>>

    @POST("/api/fridge/ingredients")
    suspend fun createIngredient(@Body ingredient: Ingredient): Response<ApiResponse<Ingredient>>
    
    // ========== 库存分类相关 ==========
    @GET("/api/inventory/categories/tree")
    suspend fun getCategoryTree(): Response<ApiResponse<List<InventoryCategory>>>
    
    @GET("/api/inventory/categories/all")
    suspend fun getAllCategories(): Response<ApiResponse<List<InventoryCategory>>>
    
    @GET("/api/inventory/categories/{id}")
    suspend fun getCategoryById(@Path("id") id: Long): Response<ApiResponse<InventoryCategory>>
    
    @POST("/api/inventory/categories/smart-match")
    suspend fun smartMatchCategory(@Body itemName: String): Response<ApiResponse<Long>>
    
    // ========== 全局搜索 ==========
    @GET("/api/search/global")
    suspend fun globalSearch(
        @Query("keyword") keyword: String,
        @Query("priorityType") priorityType: String = "relevance",
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<GlobalSearchResult>>

    // ========== 文件上传 ==========
    @Multipart
    @POST("/api/upload/image")
    suspend fun uploadImage(@Part file: MultipartBody.Part, @Query("category") category: String = "other"): Response<ApiResponse<String>>

    @Multipart
    @POST("/api/upload/images")
    suspend fun uploadImages(@Part files: List<MultipartBody.Part>): Response<ApiResponse<List<String>>>

    // ========== 好友相关 ==========
    @GET("/api/friends/search")
    suspend fun searchFriends(@Query("query") query:String): Response<ApiResponse<List<FriendSearchUser>>>
    @GET("/api/friends/invitations")
    suspend fun friendInvitations(): Response<ApiResponse<List<FriendInvitation>>>
    @POST("/api/friends/invitations/{sender}/respond")
    suspend fun respondFriend(@Path("sender") sender:Long,@Body body:Map<String,Boolean>): Response<ApiResponse<Unit>>
    @POST("/api/friends/add")
    suspend fun addFriend(@Body request: Map<String, Long>): Response<ApiResponse<Unit>>

    @GET("/api/friends/list")
    suspend fun getFriendsList(): Response<ApiResponse<List<Friendship>>>

    @DELETE("/api/friends/{friendId}")
    suspend fun deleteFriend(@Path("friendId") friendId: Long): Response<ApiResponse<Unit>>

    @PUT("/api/friends/{friendId}/nickname")
    suspend fun updateFriendNickname(
        @Path("friendId") friendId: Long,
        @Body request: Map<String, String>
    ): Response<ApiResponse<Unit>>

    // ========== 群组相关 ==========
    @POST("/api/groups/create")
    suspend fun createGroup(@Body request: CreateGroupRequest): Response<ApiResponse<GroupChat>>

    @GET("/api/groups/list")
    suspend fun getGroupsList(): Response<ApiResponse<List<GroupChat>>>

    @GET("/api/groups/joined")
    suspend fun getJoinedGroups(): Response<ApiResponse<List<GroupChat>>>

    @GET("/api/groups/created")
    suspend fun getCreatedGroups(): Response<ApiResponse<List<GroupChat>>>

    @GET("/api/groups/{groupId}")
    suspend fun getGroupDetail(@Path("groupId") groupId: Long): Response<ApiResponse<GroupChat>>

    @POST("/api/groups/{groupId}/members")
    suspend fun addGroupMembers(
        @Path("groupId") groupId: Long,
        @Body request: Map<String, @JvmSuppressWildcards List<Long>>
    ): Response<ApiResponse<Unit>>

    @DELETE("/api/groups/{groupId}/members/{memberId}")
    suspend fun removeGroupMember(
        @Path("groupId") groupId: Long,
        @Path("memberId") memberId: Long
    ): Response<ApiResponse<Unit>>

    @PUT("/api/groups/{groupId}/nickname")
    suspend fun updateGroupNickname(
        @Path("groupId") groupId: Long,
        @Body request: GroupNicknameRequest
    ): Response<ApiResponse<Unit>>

    @POST("/api/groups/{groupId}/leave")
    suspend fun leaveGroup(@Path("groupId") groupId: Long): Response<ApiResponse<Unit>>

    @PUT("/api/groups/{groupId}")
    suspend fun updateGroup(
        @Path("groupId") groupId: Long,
        @Body request: com.familyrecipes.android.data.model.GroupUpdateRequest
    ): Response<ApiResponse<Unit>>

    @DELETE("/api/groups/{groupId}")
    suspend fun dismissGroup(@Path("groupId") groupId: Long): Response<ApiResponse<Unit>>

    @POST("/api/recipes/{id}/share-chat") suspend fun shareRecipeChat(@Path("id") id: Long, @Body body: ChatShareRequest): Response<ApiResponse<Message>>

    @POST("/api/recipes/{id}/share-to") suspend fun shareRecipeToUser(@Path("id") id: Long, @Body body: Map<String, Long>): Response<ApiResponse<RecipeUserShareAck>>

    @GET("/api/recipes/{id}/like-members") suspend fun recipeLikeMembers(@Path("id") id: Long, @Query("kitchenId") kitchenId: Long): Response<ApiResponse<List<GroupLikeMember>>>

    @POST("/api/recipes/{id}/like-for") suspend fun markLikeFor(@Path("id") id: Long, @Body body: LikeForRequest): Response<ApiResponse<Boolean>>

    // ========== 消息相关 ==========
    @POST("/api/messages/send")
    suspend fun sendMessage(@Body request: SendMessageRequest): Response<ApiResponse<Message>>

    @GET("/api/messages/list")
    suspend fun getMessages(
        @Query("groupId") groupId: Long,
        @Query("pageNum") pageNum: Int = 1,
        @Query("pageSize") pageSize: Int = 50
    ): Response<ApiResponse<List<Message>>>

    @POST("/api/messages/recall")
    suspend fun recallMessage(@Body request: Map<String, Long>): Response<ApiResponse<Message>>

    @POST("/api/messages/read")
    suspend fun markAsRead(@Body request: Map<String, Long>): Response<ApiResponse<Unit>>

    @GET("/api/messages/unread")
    suspend fun getUnreadCount(@Query("groupId") groupId: Long): Response<ApiResponse<Int>>

    @GET("/api/kitchens") suspend fun getKitchens(): Response<ApiResponse<List<Kitchen>>>
    @POST("/api/kitchens") suspend fun createKitchen(@Body kitchen: Kitchen): Response<ApiResponse<Kitchen>>
    @PUT("/api/kitchens/{id}") suspend fun renameKitchen(@Path("id") id: Long, @Body kitchen: Kitchen): Response<ApiResponse<Kitchen>>
    @GET("/api/kitchens/{id}/memo") suspend fun getKitchenMemo(@Path("id") id: Long): Response<ApiResponse<KitchenMemo>>
    @PUT("/api/kitchens/{id}/memo") suspend fun saveKitchenMemo(@Path("id") id: Long, @Body memo: KitchenMemo): Response<ApiResponse<KitchenMemo>>
    @GET("/api/messages/search") suspend fun searchMessages(@Query("query") query: String,
        @Query("beforeId") beforeId: Long = Long.MAX_VALUE): Response<ApiResponse<List<Message>>>

    @GET("/api/messages/sync") suspend fun syncMessages(@Query("groupId") groupId: Long,
        @Query("afterId") afterId: Long, @Query("limit") limit: Int = 200): Response<ApiResponse<List<Message>>>
    @GET("/api/upload/trash") suspend fun getMediaTrash(): Response<ApiResponse<List<MediaTrashItem>>>
    @GET("/api/trash") suspend fun getTrash(): Response<ApiResponse<List<TrashEntry>>>
    @POST("/api/trash/{type}/{id}/restore") suspend fun restoreTrash(@Path("type") type:String,@Path("id") id:String): Response<ApiResponse<Unit>>
    @POST("/api/upload/files/{filename}/restore") suspend fun restoreMedia(@Path("filename") filename:String): Response<ApiResponse<Unit>>
    // ---------- 批量导入 ----------
    @Multipart
    @POST("/api/import/upload")
    suspend fun importRecipes(@Part file: MultipartBody.Part,
        @Query("kitchen_id") kitchenId: Long? = null): Response<ApiResponse<ImportResult>>

    @GET("/api/import/batches")
    suspend fun importBatches(@Query("limit") limit: Int = 100): Response<ApiResponse<List<ImportBatchSummary>>>

    @GET("/api/import/batches/{batchId}")
    suspend fun importBatchDetail(@Path("batchId") batchId: String,
        @Query("status") status: String? = null): Response<ApiResponse<ImportBatchDetail>>

    @DELETE("/api/import/batches/{batchId}")
    suspend fun deleteImportBatch(@Path("batchId") batchId: String): Response<ApiResponse<DeleteImportBatchResult>>

    @GET("/api/import/history")
    suspend fun importHistory(@Query("status") status: String? = null,
        @Query("limit") limit: Int = 200,
        @Query("batch_id") batchId: String? = null): Response<ApiResponse<List<ImportHistoryRow>>>

    @POST("/api/import/history/{id}/reviewed")
    suspend fun markImportReviewed(@Path("id") id: Long): Response<ApiResponse<Boolean>>

    // ---------- AI 菜谱整理 / AI 用量账单 / 批量菜谱操作 ----------
    @POST("/api/recipes/ai-parse")
    suspend fun aiParseRecipe(@Body body: AiParseRecipeRequest): Response<ApiResponse<AiParsedRecipeDraft>>

    @GET("/api/ai/usage/my")
    suspend fun myAiUsage(): Response<ApiResponse<MyAiUsageOverview>>

    @GET("/api/recipes/family-members")
    suspend fun recipeFamilyMembers(@Query("kitchenId") kitchenId: Long? = null): Response<ApiResponse<List<GroupLikeMember>>>

    @GET("/api/recipes/similar")
    suspend fun similarRecipes(
        @Query("name") name: String,
        @Query("excludeId") excludeId: Long? = null
    ): Response<ApiResponse<List<SimilarRecipeCandidate>>>

    @POST("/api/recipes/batch-action")
    suspend fun batchRecipeAction(@Body body: BatchRecipeActionRequest): Response<ApiResponse<Map<String, Int>>>

    @GET("/api/recipes/recommendations") suspend fun recommendations(@Query("mode") mode:String,
        @Query("kitchenId") kitchenId:Long?,@Query("seed") seed:String): Response<ApiResponse<PageResult<Recipe>>>

    // ---------- 用户问题反馈与 Bug Report ----------
    @POST("/api/feedback")
    suspend fun submitFeedback(@Body body: FeedbackSubmitRequest): Response<ApiResponse<Map<String, Any>>>

    @GET("/api/feedback/my")
    suspend fun myFeedback(): Response<ApiResponse<List<FeedbackItem>>>
}
