package com.familyrecipes.controller;

import com.familyrecipes.common.PageResult;
import com.familyrecipes.common.Result;
import com.familyrecipes.entity.*;
import com.familyrecipes.service.RecipeService;
import com.familyrecipes.service.ExternalLinkParseService;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 菜谱控制器
 */
@RestController
@RequestMapping("/api/recipes")
public class RecipeController {
    
    private static final Logger log = LoggerFactory.getLogger(RecipeController.class);

    @Autowired
    private RecipeService recipeService;
    @Autowired private com.familyrecipes.service.RecipeLikeService recipeLikeService;
    
    @Autowired
    private ExternalLinkParseService externalLinkParseService;
    @Autowired
    private com.familyrecipes.ai.RecipeAgentService recipeAgentService;

    @Autowired private com.familyrecipes.mapper.RecommendationMapper recommendations;
    @Autowired private com.familyrecipes.service.KitchenService kitchens;
    @Autowired private java.time.Clock clock;
    @GetMapping("/recommendations")
    public Result<PageResult<Recipe>> recommend(@RequestParam(defaultValue="discovery") String mode,
        @RequestParam(required=false) Long kitchenId,@RequestParam(defaultValue="0") String seed,HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        if(!java.util.Set.of("discovery","inventory").contains(mode) || seed.length()>64)
            throw new com.familyrecipes.common.ApiException(400,"推荐参数不合法");
        if(mode.equals("inventory")) kitchens.requireMember(kitchenId,userId);
        var ids=recommendations.recommend(userId,kitchenId,mode,seed,java.time.LocalDate.now(clock));
        var list=ids.stream().map(id->recipeService.getRecipeDetail(id,userId)).toList();
        return Result.success(new PageResult<>(list,(long)list.size(),1,20));
    }

    /**
     * 创建菜谱
     */
    @PostMapping
    public Result<Recipe> createRecipe(@RequestBody CreateRecipeRequest request, 
                                       HttpServletRequest httpRequest) {
        try {
            Long userId = (Long) httpRequest.getAttribute("userId");
            request.getRecipe().setCreatorId(userId);
            
            Recipe recipe = recipeService.createRecipe(
                request.getRecipe(),
                request.getTags(),
                request.getIngredients(),
                request.getSteps(),
                request.getCookUserIds(),
                request.getExternalRecipes(),
                request.getRestaurantLinks()
            );
            return Result.success(recipe);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 更新菜谱
     */
    @PutMapping("/{id}")
    public Result<Recipe> updateRecipe(@PathVariable Long id,
                                       @RequestBody CreateRecipeRequest request,
                                       HttpServletRequest httpRequest) {
        try {
            Long userId = (Long) httpRequest.getAttribute("userId");
            request.getRecipe().setId(id);
            request.getRecipe().setCreatorId(userId);
            
            Recipe recipe = recipeService.updateRecipe(
                request.getRecipe(),
                request.getTags(),
                request.getIngredients(),
                request.getSteps(),
                request.getCookUserIds(),
                request.getExternalRecipes(),
                request.getRestaurantLinks()
            );
            return Result.success(recipe);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 删除菜谱
     */
    @DeleteMapping("/{id}")
    public Result<Void> deleteRecipe(@PathVariable Long id, HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            recipeService.deleteRecipe(id, userId);
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /** 随手记：只要菜名和一句备注。 */
    @PostMapping("/quick")
    public Result<Recipe> quickCreate(@RequestBody QuickRecipeRequest body, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(recipeService.quickCreate(body.name, body.note, body.kitchenId, userId));
    }

    /** AI Agent 单道菜谱文字智能整理：输入一大段自由文本，结构化提取菜名、食材、步骤、标签与链接，并记录用户 Token/费用。 */
    @PostMapping("/ai-parse")
    public Result<com.familyrecipes.ai.RecipeAgentService.ParsedRecipeDraft> aiParseRecipe(
            @RequestBody AiParseRecipeRequest body, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(recipeAgentService.parseFromText(userId, body == null ? null : body.getText()));
    }

    /** 获取当前用户可标记「爱吃」的家庭成员列表（支持批量标记）。 */
    @GetMapping("/family-members")
    public Result<List<com.familyrecipes.service.RecipeLikeService.GroupLikeMember>> familyMembers(
            @RequestParam(required = false) Long kitchenId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(recipeLikeService.familyMembers(kitchenId, userId));
    }

    /** 多选菜谱批量操作：批量标记家人爱吃 / 批量收藏 / 批量标为我会做。 */
    @PostMapping("/batch-action")
    public Result<java.util.Map<String, Object>> batchAction(
            @RequestBody BatchRecipeActionRequest body, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (body == null || body.getAction() == null) {
            throw new com.familyrecipes.common.ApiException(400, "请选择批量操作类型");
        }
        boolean val = body.getValue() == null || body.getValue();
        int updated = switch (body.getAction()) {
            case "like_for" -> recipeLikeService.batchLikeFor(userId, body.getRecipeIds(), body.getTargetUserIds(), val);
            case "favorite" -> recipeService.batchSetFavorite(userId, body.getRecipeIds(), val);
            case "known" -> recipeService.batchSetKnown(userId, body.getRecipeIds(), val);
            default -> throw new com.familyrecipes.common.ApiException(400, "不支持的批量操作类型");
        };
        return Result.success(java.util.Map.of("updated", updated));
    }

    /**
     * 获取菜谱详情
     */
    @GetMapping("/{id}")
    public Result<Recipe> getRecipeDetail(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Recipe recipe = recipeService.viewRecipe(id, userId);
        if (recipe == null) {
            return Result.error(404, "菜谱不存在");
        }
        return Result.success(recipe);
    }

    /**
     * 搜索菜谱
     */
    @GetMapping("/search")
    public Result<PageResult<Recipe>> searchRecipes(
            @RequestParam(required = false) Long kitchenId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String tagType,
            @RequestParam(required = false) String tagValue,
            @RequestParam(required = false) List<Long> ingredientIds,
            @RequestParam(required = false) Long creatorId,
            @RequestParam(required = false) String creatorUsername,
            @RequestParam(required = false) String orderBy,
            @RequestParam(required = false) Long likedByUserId,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "20") Integer pageSize,
            HttpServletRequest request) {
        
        Long userId = (Long) request.getAttribute("userId");
        PageResult<Recipe> result = recipeService.searchRecipes(
            keyword, tagType, tagValue, ingredientIds, creatorId,
            null, null, creatorUsername, orderBy, pageNum, pageSize, userId, kitchenId, likedByUserId
        );
        return Result.success(result);
    }

    /**
     * 获取我创建的菜谱
     */
    @GetMapping("/my-created")
    public Result<PageResult<Recipe>> getMyCreatedRecipes(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "20") Integer pageSize,
            HttpServletRequest request) {
        
        Long userId = (Long) request.getAttribute("userId");
        PageResult<Recipe> result = recipeService.searchRecipes(
            null, null, null, null, userId,
            null, null, null, null, pageNum, pageSize, userId
        );
        return Result.success(result);
    }

    /**
     * 获取我收藏的菜谱
     */
    @GetMapping("/my-favorites")
    public Result<PageResult<Recipe>> getMyFavorites(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "20") Integer pageSize,
            HttpServletRequest request) {
        
        Long userId = (Long) request.getAttribute("userId");
        PageResult<Recipe> result = recipeService.searchRecipes(
            null, null, null, null, null,
            userId, null, null, null, pageNum, pageSize, userId
        );
        return Result.success(result);
    }

    /** 我喜欢的菜谱（heart，不是五角星收藏）。 */
    @GetMapping("/my-likes")
    public Result<PageResult<Recipe>> getMyLikes(
            @RequestParam(defaultValue="1") Integer pageNum,
            @RequestParam(defaultValue="20") Integer pageSize,
            HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        return Result.success(recipeLikeService.myLikes(userId,pageNum,pageSize));
    }

    /** 当前厨房所在家庭群里，有可见喜欢菜谱的成员。 */
    @GetMapping("/group-likes")
    public Result<List<com.familyrecipes.service.RecipeLikeService.GroupLikeMember>> groupLikes(
            @RequestParam Long kitchenId, HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        return Result.success(recipeLikeService.groupMembers(kitchenId,userId));
    }

    /** 家庭成员对这道菜是否爱吃，用于代标记面板。 */
    @GetMapping("/{id}/like-members")
    public Result<List<com.familyrecipes.service.RecipeLikeService.GroupLikeMember>> likeMembers(
            @PathVariable Long id, @RequestParam Long kitchenId, HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        return Result.success(recipeLikeService.likeMembers(kitchenId, id, userId));
    }

    /** 代家人标记「爱吃」，之后首页可按该成员过滤。 */
    @PostMapping("/{id}/like-for")
    public Result<Boolean> toggleLikeFor(@PathVariable Long id, @RequestBody java.util.Map<String,Object> body,
                                         HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        Long target = body.get("user_id") == null ? null : ((Number) body.get("user_id")).longValue();
        boolean liked = !Boolean.FALSE.equals(body.get("liked"));
        return Result.success(recipeLikeService.toggleFor(userId, id, target, liked));
    }

    /** 喜欢/取消喜欢（heart）。 */
    @PostMapping("/{id}/like")
    public Result<Boolean> toggleLike(@PathVariable Long id, HttpServletRequest request) {
        Long userId=(Long)request.getAttribute("userId");
        return Result.success(recipeLikeService.toggle(userId,id));
    }

    /**
     * 收藏/取消收藏
     */
    @PostMapping("/{id}/favorite")
    public Result<Boolean> toggleFavorite(@PathVariable Long id, HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            boolean isFavorite = recipeService.toggleFavorite(userId, id);
            return Result.success(isFavorite);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }
    
    /**
     * 差评/取消差评
     */
    @PostMapping("/{id}/dislike")
    public Result<Boolean> toggleDislike(@PathVariable Long id, HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            boolean isDisliked = recipeService.toggleDislike(userId, id);
            return Result.success(isDisliked);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 智能解析外部链接
     * 
     * @param request HTTP请求
     * @param parseRequest 包含粘贴文本的请求体
     * @return 解析后的ExternalRecipe对象
     */
    @PostMapping("/parse-external-link")
    public Result<ExternalRecipe> parseExternalLink(HttpServletRequest request,
                                                     @RequestBody ParseLinkRequest parseRequest) {
        try {
            log.info("收到解析请求，pastedText: {}", parseRequest != null ? parseRequest.getPastedText() : "null");
            
            Long userId = (Long) request.getAttribute("userId");
            
            if (parseRequest == null || parseRequest.getPastedText() == null || parseRequest.getPastedText().trim().isEmpty()) {
                return Result.error("请求参数不能为空");
            }
            
            ExternalRecipe result = externalLinkParseService.parseExternalLink(
                parseRequest.getPastedText(), 
                userId
            );
            
            if (result == null) {
                return Result.error("无法解析该链接，请检查链接格式是否正确");
            }
            
            return Result.success(result);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析链接时发生异常", e);
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }
    
    /** 菜谱创建者给某条外部做法补充/修改备注。 */
    @PutMapping("/{id}/external-links/{linkId}/note")
    public Result<Void> updateExternalLinkNote(@PathVariable Long id, @PathVariable Long linkId,
                                               @RequestBody java.util.Map<String, String> body,
                                               HttpServletRequest request) {
        recipeService.updateExternalLinkNote(id, linkId, body.get("note"), (Long) request.getAttribute("userId"));
        return Result.success();
    }

    /** 菜谱创建者给某条饭店/外卖链接补充/修改备注。 */
    @PutMapping("/{id}/restaurant-links/{linkId}/note")
    public Result<Void> updateRestaurantLinkNote(@PathVariable Long id, @PathVariable Long linkId,
                                                 @RequestBody java.util.Map<String, String> body,
                                                 HttpServletRequest request) {
        recipeService.updateRestaurantLinkNote(id, linkId, body.get("note"), (Long) request.getAttribute("userId"));
        return Result.success();
    }

    /**
     * 添加外链食谱（旧接口，保持向后兼容）
     */
    @PostMapping("/{id}/external-links")
    public Result<Void> addExternalRecipe(@PathVariable Long id,
                                           @RequestBody ExternalRecipe externalRecipe,
                                           HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            externalRecipe.setRecipeId(id);
            externalRecipe.setAddedBy(userId);
            recipeService.addExternalRecipe(externalRecipe);
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 记录烹饪
     */
    @PostMapping("/{id}/cook")
    public Result<Void> recordCooking(@PathVariable Long id, HttpServletRequest request) {
        try {
            recipeService.recordCooking(id, (Long) request.getAttribute("userId"));
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 获取最近常做的菜
     */
    @GetMapping("/recently-cooked")
    public Result<List<Recipe>> getRecentlyCooked(@RequestParam(defaultValue = "10") int limit, HttpServletRequest request) {
        List<Recipe> recipes = recipeService.getRecentlyCooked(limit, (Long) request.getAttribute("userId"));
        return Result.success(recipes);
    }

    /**
     * 获取标签选项
     */
    @GetMapping("/cuisines/tree")
    public Result<List<java.util.Map<String,Object>>> cuisineTree(HttpServletRequest request) {
        return Result.success(com.familyrecipes.service.CuisineCatalog.tree("en".equals(com.familyrecipes.translation.TranslationService.language(request.getHeader("Accept-Language")))));
    }

    @GetMapping("/tags/{tagType}/options")
    public Result<List<java.util.Map<String,String>>> tagOptions(@PathVariable String tagType,HttpServletRequest request) {
        return Result.success(recipeService.getTagValues(tagType,(Long)request.getAttribute("userId")).stream()
            .map(value -> java.util.Map.of("value",value,"name",value)).toList());
    }

    @GetMapping("/tags/{tagType}")
    public Result<List<String>> getTagValues(@PathVariable String tagType, HttpServletRequest request) {
        List<String> values = recipeService.getTagValues(tagType, (Long) request.getAttribute("userId"));
        return Result.success(values);
    }

    @Data
    static class CreateRecipeRequest {
        private Recipe recipe;
        private List<RecipeTag> tags;
        private List<RecipeIngredient> ingredients;
        private List<CookingStep> steps;
        private List<Long> cookUserIds;
        private List<ExternalRecipe> externalRecipes;
        private List<RestaurantLink> restaurantLinks;
    }

    @Data
    static class QuickRecipeRequest {
        private String name;
        private String note;
        private Long kitchenId;
    }

    @Data
    static class AiParseRecipeRequest {
        private String text;
    }

    @Data
    static class BatchRecipeActionRequest {
        private List<Long> recipeIds;
        private String action;
        private List<Long> targetUserIds;
        private Boolean value;
    }
    
    public static class ParseLinkRequest {
        @JsonProperty("pastedText")
        private String pastedText;
        
        public ParseLinkRequest() {}
        
        public ParseLinkRequest(String pastedText) {
            this.pastedText = pastedText;
        }
        
        @JsonProperty("pastedText")
        public String getPastedText() {
            return pastedText;
        }
        
        @JsonProperty("pastedText")
        public void setPastedText(String pastedText) {
            this.pastedText = pastedText;
        }
        
        @Override
        public String toString() {
            return "ParseLinkRequest{pastedText='" + pastedText + "'}";
        }
    }
}

