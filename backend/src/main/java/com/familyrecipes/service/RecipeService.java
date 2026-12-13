package com.familyrecipes.service;

import com.familyrecipes.common.PageResult;
import com.familyrecipes.entity.*;
import com.familyrecipes.mapper.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 菜谱服务
 */
@Service
public class RecipeService {
    
    private static final Logger log = LoggerFactory.getLogger(RecipeService.class);

    @Autowired
    private RecipeMapper recipeMapper;

    @Autowired
    private RecipeTagMapper recipeTagMapper;

    @Autowired
    private RecipeIngredientMapper recipeIngredientMapper;

    @Autowired
    private CookingStepMapper cookingStepMapper;

    @Autowired
    private ExternalRecipeMapper externalRecipeMapper;

    @Autowired
    private RestaurantLinkMapper restaurantLinkMapper;

    @Autowired
    private RecipeCookMapper recipeCookMapper;

    @Autowired
    private UserFavoriteMapper userFavoriteMapper;
    
    @Autowired
    private UserDislikeMapper userDislikeMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private RecipeAccessService access;
    @Autowired private MediaService media;
    @Autowired private RecipeLikeService likeService;
    @Autowired private KitchenService kitchens;
    @Autowired private RecipeImageMapper images;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate db;

    private void normalizeLink(ExternalRecipe link,int position) {
        if(link==null || link.getTitle()==null || link.getTitle().isBlank() || link.getTitle().length()>200
            || link.getUrl()==null || link.getUrl().length()>500 || link.getNotes()!=null && link.getNotes().length()>2000)
            throw new com.familyrecipes.common.ApiException(400,"外链标题、地址或备注不合法（备注最多2000字）");
        try {
            var uri=java.net.URI.create(link.getUrl().trim());
            if(!java.util.List.of("https","http").contains(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null) throw new IllegalArgumentException();
            link.setUrl(uri.toString());
        } catch(Exception e) { throw new com.familyrecipes.common.ApiException(400,"外部链接必须是有效的HTTP或HTTPS地址"); }
        link.setSource(com.familyrecipes.util.ExternalLinkParser.sourceForUrl(link.getUrl()));
        link.setSortOrder(position);
    }

    private void normalizeRestaurantLink(RestaurantLink link, int position) {
        if (link == null || link.getTitle() == null || link.getTitle().isBlank() || link.getTitle().length() > 200
            || link.getUrl() == null || link.getUrl().length() > 1000
            || link.getNotes() != null && link.getNotes().length() > 2000)
            throw new com.familyrecipes.common.ApiException(400, "饭店链接名称、地址或备注不合法（名称最多200字，地址最多1000字，备注最多2000字）");
        try {
            var uri = java.net.URI.create(link.getUrl().trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if (!java.util.List.of("https", "http").contains(scheme) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
            link.setUrl(uri.toString());
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(400, "饭店链接必须是有效的HTTP或HTTPS地址");
        }
        link.setTitle(link.getTitle().trim());
        link.setSource(com.familyrecipes.util.ExternalLinkParser.sourceForUrl(link.getUrl()));
        link.setSortOrder(position);
    }

    private void validateRestaurantLinks(List<RestaurantLink> links) {
        if (links == null) return;
        if (links.size() > 30) throw new com.familyrecipes.common.ApiException(400, "最多添加30个饭店链接");
        for (int i = 0; i < links.size(); i++) normalizeRestaurantLink(links.get(i), i);
    }

    /**
     * Public recipes must carry at least one owned image. No placeholder or generated cover is
     * created: an image-less recipe must be saved as private instead.
     */
    private void requirePublicImage(Long recipeId, String visibility) {
        if (!"public".equals(visibility)) return;
        String image = db.queryForObject(
            "SELECT COALESCE(NULLIF(cover_image,''),"
            + "(SELECT url FROM recipe_image WHERE recipe_id=? AND COALESCE(url,'')<>'' ORDER BY position,id LIMIT 1),"
            + "(SELECT image FROM cooking_step WHERE recipe_id=? AND COALESCE(image,'')<>'' ORDER BY step_number,id LIMIT 1),"
            + "'') FROM recipe WHERE id=?",
            String.class, recipeId, recipeId, recipeId);
        if (image == null || image.isBlank())
            throw new com.familyrecipes.common.ApiException(400,
                "公开菜谱至少需要一张图片，请先添加图片或设为仅自己可见 / Public recipes need at least one image");
    }

    private void validateMedia(Recipe recipe, List<CookingStep> steps, List<ExternalRecipe> links) {
        if (links != null) {
            if (links.size()>30) throw new com.familyrecipes.common.ApiException(400,"最多添加30个外部链接");
            for(int i=0;i<links.size();i++) normalizeLink(links.get(i),i);
        }
        if(recipe.getImages()!=null) {
            if(recipe.getImages().size()>30) throw new com.familyrecipes.common.ApiException(400,"最多30张图片");
            int position=0;
            for(RecipeImage image:recipe.getImages()) {
                if(image.getUrl()==null || image.getUrl().length()>500 || image.getCaption()!=null && image.getCaption().length()>1000)
                    throw new com.familyrecipes.common.ApiException(400,"图片信息不合法");
                media.validateCategory(image.getCategory());
                media.requireOwned(image.getUrl(),recipe.getCreatorId());
                image.setPosition(position++);
            }
        }
        media.requireOwned(recipe.getCoverImage(), recipe.getCreatorId());
        if (steps != null) for (CookingStep step : steps) media.requireOwned(step.getImage(), recipe.getCreatorId());
        if (links != null) for (ExternalRecipe link : links) media.requireOwned(link.getThumbnail(), recipe.getCreatorId());
    }

    private java.util.Set<String> mediaUrls(Long id) {
        java.util.Set<String> urls=new java.util.HashSet<>();
        Recipe recipe=recipeMapper.findById(id);
        if(recipe!=null) urls.add(recipe.getCoverImage());
        images.list(id).forEach(image->urls.add(image.getUrl()));
        cookingStepMapper.findByRecipeId(id).forEach(step->urls.add(step.getImage()));
        externalRecipeMapper.findByRecipeId(id).forEach(link->urls.add(link.getThumbnail()));
        urls.remove(null);return urls;
    }

    /**
     * 创建菜谱
     */
    @Transactional
    public Recipe createRecipe(Recipe recipe, List<RecipeTag> tags, 
                               List<RecipeIngredient> ingredients,
                               List<CookingStep> steps,
                               List<Long> cookUserIds,
                               List<ExternalRecipe> externalRecipes) {
        return createRecipe(recipe, tags, ingredients, steps, cookUserIds, externalRecipes, null);
    }

    @Transactional
    public Recipe createRecipe(Recipe recipe, List<RecipeTag> tags, 
                               List<RecipeIngredient> ingredients,
                               List<CookingStep> steps,
                               List<Long> cookUserIds,
                               List<ExternalRecipe> externalRecipes,
                               List<RestaurantLink> restaurantLinks) {
        if (recipe.getVisibility() == null) recipe.setVisibility("public");
        access.validateSharing(recipe);
        if(recipe.getCookingTime()!=null && (recipe.getCookingTime()<1 || recipe.getCookingTime()>10080)) throw new com.familyrecipes.common.ApiException(400,"耗时须为1至10080分钟");
        if(steps!=null && (steps.size()>100 || steps.stream().anyMatch(step->step.getDescription()==null || step.getDescription().isBlank() || step.getDescription().length()>10000))) throw new com.familyrecipes.common.ApiException(400,"请填写每一步的做法，最多100步");
        if(recipe.getId()==null && recipe.getSourceRecipeId()!=null){access.requireRead(recipe.getSourceRecipeId(),recipe.getCreatorId());recipe.setSourceRecipeName(recipeMapper.findById(recipe.getSourceRecipeId()).getName());}
        // An adaptation is created only on explicit save. Copy only media belonging to
        // the readable source; arbitrary other users' URLs still fail ownership checks.
        if (recipe.getSourceRecipeId()!=null) {
            var sourceUrls=mediaUrls(recipe.getSourceRecipeId());
            Map<String,String> copies=new HashMap<>();
            java.util.function.Function<String,String> copy=url -> url!=null && sourceUrls.contains(url)
                ? copies.computeIfAbsent(url,u->media.copyForOwner(u,recipe.getCreatorId())) : url;
            recipe.setCoverImage(copy.apply(recipe.getCoverImage()));
            if(recipe.getImages()!=null) recipe.getImages().forEach(i->i.setUrl(copy.apply(i.getUrl())));
            if(steps!=null) steps.forEach(i->i.setImage(copy.apply(i.getImage())));
            if(externalRecipes!=null) externalRecipes.forEach(i->i.setThumbnail(copy.apply(i.getThumbnail())));
        }
        validateMedia(recipe, steps, externalRecipes);
        validateRestaurantLinks(restaurantLinks);
        // 插入菜谱
        recipeMapper.insert(recipe);
        Long recipeId = recipe.getId();
        
        log.info("创建菜谱成功，ID: {}, 名称: {}", recipeId, recipe.getName());

        tags = RecipeSmartHelper.enrichTags(recipe, tags, ingredients, steps);
        tags = RecipeClassification.complete(recipe.getName(), tags);
        // 插入标签
        if (tags != null) {
            log.info("开始插入标签，数量: {}", tags.size());
            for (RecipeTag tag : tags) {
                tag.setRecipeId(recipeId);
                recipeTagMapper.insert(tag);
                log.info("插入标签: type={}, value={}", tag.getTagType(), tag.getTagValue());
            }
        }

        // 插入食材
        if (ingredients != null) {
            for (RecipeIngredient ingredient : ingredients) {
                ingredient.setRecipeId(recipeId);
                recipeIngredientMapper.insert(ingredient);
            }
        }

        // 插入步骤
        if (steps != null) {
            for (CookingStep step : steps) {
                step.setRecipeId(recipeId);
                cookingStepMapper.insert(step);
            }
        }

        // 插入会做的人
        if (cookUserIds != null) {
            for (Long userId : cookUserIds) {
                recipeCookMapper.insert(recipeId, userId, 3);
            }
        }
        
        // 插入外部链接
        if (externalRecipes != null) {
            for (ExternalRecipe externalRecipe : externalRecipes) {
                externalRecipe.setRecipeId(recipeId);
                externalRecipe.setAddedBy(recipe.getCreatorId());
                externalRecipeMapper.insert(externalRecipe);
            }
        }

        // 插入外部饭店/外卖链接
        if (restaurantLinks != null) {
            for (RestaurantLink restaurantLink : restaurantLinks) {
                restaurantLink.setRecipeId(recipeId);
                restaurantLink.setAddedBy(recipe.getCreatorId());
                restaurantLinkMapper.insert(restaurantLink);
            }
        }

        if(recipe.getImages()!=null) {
            images.delete(recipeId);
            for(RecipeImage image:recipe.getImages()) images.insert(recipeId,image);
        }
        requirePublicImage(recipeId, recipe.getVisibility());
        if(recipe.getSourceRecipeId()!=null) db.update(
            "INSERT INTO recipe_provenance(recipe_id,source_identity,metadata) "
            + "SELECT ?,SHA2(CONCAT(source_identity,':adaptation:',?),256),"
            + "JSON_SET(metadata,'$.adapted_from_recipe_id',?,'$.adapted_by_user_id',?,"
            + "'$.modifications',CONCAT(COALESCE(JSON_UNQUOTE(JSON_EXTRACT(metadata,'$.modifications')),''),' User adaptation.')) "
            + "FROM recipe_provenance WHERE recipe_id=?",recipeId,recipeId,recipe.getSourceRecipeId(),recipe.getCreatorId(),recipe.getSourceRecipeId());
        return getRecipeDetail(recipeId, recipe.getCreatorId());
    }

    /**
     * 更新菜谱
     */
    @Transactional
    public Recipe updateRecipe(Recipe recipe, List<RecipeTag> tags,
                               List<RecipeIngredient> ingredients,
                               List<CookingStep> steps,
                               List<Long> cookUserIds,
                               List<ExternalRecipe> externalRecipes) {
        return updateRecipe(recipe, tags, ingredients, steps, cookUserIds, externalRecipes, null);
    }

    @Transactional
    public Recipe updateRecipe(Recipe recipe, List<RecipeTag> tags,
                               List<RecipeIngredient> ingredients,
                               List<CookingStep> steps,
                               List<Long> cookUserIds,
                               List<ExternalRecipe> externalRecipes,
                               List<RestaurantLink> restaurantLinks) {
        access.requireEdit(recipe.getId(), recipe.getCreatorId());
        tags = RecipeSmartHelper.enrichTags(recipe, tags, ingredients, steps);
        tags = RecipeClassification.complete(recipe.getName(), tags);
        var previousUrls=mediaUrls(recipe.getId());
        access.validateSharing(recipe);
        if(recipe.getCookingTime()!=null && (recipe.getCookingTime()<1 || recipe.getCookingTime()>10080)) throw new com.familyrecipes.common.ApiException(400,"耗时须为1至10080分钟");
        if(steps!=null && (steps.size()>100 || steps.stream().anyMatch(step->step.getDescription()==null || step.getDescription().isBlank() || step.getDescription().length()>10000))) throw new com.familyrecipes.common.ApiException(400,"请填写每一步的做法，最多100步");
        if(recipe.getId()==null && recipe.getSourceRecipeId()!=null){access.requireRead(recipe.getSourceRecipeId(),recipe.getCreatorId());recipe.setSourceRecipeName(recipeMapper.findById(recipe.getSourceRecipeId()).getName());}
        validateMedia(recipe, steps, externalRecipes);
        validateRestaurantLinks(restaurantLinks);
        recipeMapper.update(recipe);
        db.update("DELETE FROM recipe_classification WHERE recipe_id=?", recipe.getId());
        db.update("DELETE FROM recipe_enrichment WHERE recipe_id=?", recipe.getId());
        Long recipeId = recipe.getId();

        // 删除并重新插入标签
        if (tags != null) {
            recipeTagMapper.deleteByRecipeId(recipeId);
            for (RecipeTag tag : tags) {
                tag.setRecipeId(recipeId);
                recipeTagMapper.insert(tag);
            }
        }

        // 删除并重新插入食材
        if (ingredients != null) {
            recipeIngredientMapper.deleteByRecipeId(recipeId);
            for (RecipeIngredient ingredient : ingredients) {
                ingredient.setRecipeId(recipeId);
                recipeIngredientMapper.insert(ingredient);
            }
        }

        // 删除并重新插入步骤
        if (steps != null) {
            cookingStepMapper.deleteByRecipeId(recipeId);
            for (CookingStep step : steps) {
                step.setRecipeId(recipeId);
                cookingStepMapper.insert(step);
            }
        }
        
        if (cookUserIds != null) {
            recipeCookMapper.deleteByRecipeId(recipeId);
            for (Long id : new java.util.LinkedHashSet<>(cookUserIds)) recipeCookMapper.insert(recipeId, id, 3);
        }
        // 删除并重新插入外部链接
        if (externalRecipes != null) {
            externalRecipeMapper.deleteByRecipeId(recipeId);
            for (ExternalRecipe externalRecipe : externalRecipes) {
                externalRecipe.setRecipeId(recipeId);
                externalRecipe.setAddedBy(recipe.getCreatorId());
                externalRecipeMapper.insert(externalRecipe);
            }
        }

        // 删除并重新插入外部饭店/外卖链接
        if (restaurantLinks != null) {
            restaurantLinkMapper.deleteByRecipeId(recipeId);
            for (RestaurantLink restaurantLink : restaurantLinks) {
                restaurantLink.setRecipeId(recipeId);
                restaurantLink.setAddedBy(recipe.getCreatorId());
                restaurantLinkMapper.insert(restaurantLink);
            }
        }

        if(recipe.getImages()!=null) {
            images.delete(recipeId);
            for(RecipeImage image:recipe.getImages()) images.insert(recipeId,image);
        }
        requirePublicImage(recipeId, recipe.getVisibility());
        previousUrls.forEach(media::retireIfUnlinked);
        return getRecipeDetail(recipeId, recipe.getCreatorId());
    }

    /**
     * 删除菜谱
     */
    @Transactional
    public void deleteRecipe(Long recipeId, Long userId) {
        access.requireDelete(recipeId, userId);
        // Keep the recipe and its children intact for 24-hour restore.
        db.update("UPDATE recipe SET deleted_at=NOW(),updated_at=NOW() WHERE id=? AND deleted_at IS NULL", recipeId);
        // A deleted recipe should not keep working public links.
        db.update("UPDATE recipe_share SET revoked_at=NOW() WHERE recipe_id=? AND revoked_at IS NULL", recipeId);
    }

    /**
     * 获取菜谱详情
     */
    public Recipe getRecipeDetail(Long recipeId, Long currentUserId) {
        access.requireRead(recipeId, currentUserId);
        Recipe recipe = recipeMapper.findById(recipeId);
        if (recipe == null) {
            return null;
        }

        // 加载关联数据
        recipe.setCreator(userMapper.findById(recipe.getCreatorId()));
        recipe.setImages(images.list(recipeId));
        recipe.setTags(recipeTagMapper.findByRecipeId(recipeId));
        recipe.setIngredients(recipeIngredientMapper.findByRecipeId(recipeId));
        recipe.setSteps(cookingStepMapper.findByRecipeId(recipeId));
        recipe.setExternalRecipes(externalRecipeMapper.findByRecipeId(recipeId));
        recipe.getExternalRecipes().forEach(l->l.setSource(com.familyrecipes.util.ExternalLinkParser.sourceForUrl(l.getUrl())));
        if (access.canViewRestaurantLinks(recipe, currentUserId)) {
            List<RestaurantLink> rLinks = restaurantLinkMapper.findByRecipeId(recipeId);
            rLinks.forEach(l -> l.setSource(com.familyrecipes.util.ExternalLinkParser.sourceForUrl(l.getUrl())));
            recipe.setRestaurantLinks(rLinks);
        } else {
            recipe.setRestaurantLinks(List.of());
        }
        recipe.setCooks(recipeCookMapper.findCooksByRecipeId(recipeId));
        recipe.setCanDelete(access.canDelete(recipe, currentUserId));

        // 设置当前用户是否收藏
        if (currentUserId != null) {
            boolean isFavorite = userFavoriteMapper.existsByUserAndRecipe(currentUserId, recipeId) > 0;
            recipe.setIsFavorite(isFavorite);
            recipe.setIsDisliked(userDislikeMapper.existsByUserAndRecipe(currentUserId, recipeId) > 0);
            recipe.setIsLiked(likeService.isLiked(currentUserId, recipeId));
        }



        return recipe;
    }

    public Recipe viewRecipe(Long id, Long userId) {
        Recipe recipe = getRecipeDetail(id, userId);
        recipeMapper.incrementViewCount(id);
        if(userId!=null) db.update("INSERT INTO recipe_view_history(user_id,recipe_id,viewed_at) VALUES(?,?,NOW()) ON DUPLICATE KEY UPDATE viewed_at=NOW()",userId,id);
        recipe.setViewCount((recipe.getViewCount() == null ? 0 : recipe.getViewCount()) + 1);
        return recipe;
    }

    /**
     * 搜索菜谱
     */
    public PageResult<Recipe> searchRecipes(String keyword, String tagType, String tagValue,
                                           List<Long> ingredientIds, Long creatorId,
                                           Long favoritedByUserId, Long cookedByUserId,
                                           String creatorUsername, String orderBy,
                                           Integer pageNum, Integer pageSize, Long viewerId) {
        return searchRecipes(keyword,tagType,tagValue,ingredientIds,creatorId,favoritedByUserId,cookedByUserId,creatorUsername,orderBy,pageNum,pageSize,viewerId,null,null);
    }
    public PageResult<Recipe> searchRecipes(String keyword,String tagType,String tagValue,List<Long> ingredientIds,Long creatorId,
        Long favoritedByUserId,Long cookedByUserId,String creatorUsername,String orderBy,Integer pageNum,Integer pageSize,Long viewerId,Long kitchenId) {
        return searchRecipes(keyword,tagType,tagValue,ingredientIds,creatorId,favoritedByUserId,cookedByUserId,creatorUsername,orderBy,pageNum,pageSize,viewerId,kitchenId,null);
    }
    public PageResult<Recipe> searchRecipes(String keyword,String tagType,String tagValue,List<Long> ingredientIds,Long creatorId,
        Long favoritedByUserId,Long cookedByUserId,String creatorUsername,String orderBy,Integer pageNum,Integer pageSize,Long viewerId,Long kitchenId,Long likedByUserId) {
        if(kitchenId!=null) kitchens.requireMember(kitchenId,viewerId);
        likeService.validateLikedBy(kitchenId,likedByUserId,viewerId);

        // “#标签”作为关键词时按标签搜索
        if (keyword != null && keyword.trim().startsWith("#")) {
            String tag = keyword.trim().substring(1).trim();
            if (!tag.isEmpty()) {
                keyword = null;
                tagType = null;
                tagValue = tag;
            }
        }

        if (pageNum < 1 || pageSize < 1 || pageSize > 100 || pageNum > 1000000)
            throw new com.familyrecipes.common.ApiException(400, "分页参数不合法");
        Map<String, Object> params = new HashMap<>();
        params.put("viewerId", viewerId);
        params.put("kitchenId", kitchenId);
        params.put("keyword", keyword);
        params.put("tagType", tagType);
        params.put("tagValue", tagValue);
        params.put("ingredientIds", ingredientIds);
        params.put("creatorId", creatorId);
        params.put("favoritedByUserId", favoritedByUserId);
        params.put("cookedByUserId", cookedByUserId);
        params.put("likedByUserId", likedByUserId);
        params.put("creatorUsername", creatorUsername);
        params.put("orderBy", orderBy);
        params.put("offset", (pageNum - 1) * pageSize);
        params.put("limit", pageSize);

        List<Recipe> recipes = recipeMapper.search(params);
        Long total = recipeMapper.countSearch(params);
        likeService.markLiked(recipes, viewerId);

        // 批量加载创建者和标签，避免一页 100 条产生 200 次查询。
        List<Long> creatorIds = recipes.stream()
            .map(Recipe::getCreatorId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        Map<Long, User> creators = creatorIds.isEmpty()
            ? Collections.emptyMap()
            : userMapper.findByIds(creatorIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));

        List<Long> recipeIds = recipes.stream().map(Recipe::getId).toList();
        Map<Long, List<RecipeTag>> tagsByRecipe = recipeIds.isEmpty()
            ? Collections.emptyMap()
            : recipeTagMapper.findByRecipeIds(recipeIds).stream()
                .collect(Collectors.groupingBy(RecipeTag::getRecipeId));

        for (Recipe recipe : recipes) {
            recipe.setCreator(creators.get(recipe.getCreatorId()));
            recipe.setTags(tagsByRecipe.getOrDefault(recipe.getId(), List.of()));
            recipe.setCanDelete(access.canDelete(recipe, viewerId));
        }

        return new PageResult<>(recipes, total, pageNum, pageSize);
    }

    /**
     * 收藏/取消收藏菜谱
     */
    @Transactional
    public boolean toggleFavorite(Long userId, Long recipeId) {
        recipeMapper.lockById(recipeId);
        access.requireRead(recipeId, userId);
        int exists = userFavoriteMapper.existsByUserAndRecipe(userId, recipeId);
        if (exists > 0) {
            // 取消收藏
            userFavoriteMapper.delete(userId, recipeId);
            recipeMapper.decrementFavoriteCount(recipeId);
            return false;
        } else {
            // 添加收藏
            userFavoriteMapper.insert(userId, recipeId);
            recipeMapper.incrementFavoriteCount(recipeId);
            db.update("""
                INSERT IGNORE INTO recipe_favorite_notification(recipient_id,actor_id,recipe_id)
                SELECT creator_id,?,id FROM recipe WHERE id=? AND creator_id<>?
                """,userId,recipeId,userId);
            return true;
        }
    }
    
    /**
     * 差评/取消差评菜谱
     */
    @Transactional
    public boolean toggleDislike(Long userId, Long recipeId) {
        recipeMapper.lockById(recipeId);
        access.requireRead(recipeId, userId);
        int exists = userDislikeMapper.existsByUserAndRecipe(userId, recipeId);
        if (exists > 0) {
            // 取消差评
            userDislikeMapper.delete(userId, recipeId);
            recipeMapper.decrementDislikeCount(recipeId);
            return false;
        } else {
            // 添加差评
            userDislikeMapper.insert(userId, recipeId);
            recipeMapper.incrementDislikeCount(recipeId);
            return true;
        }
    }

    /**
     * 添加外链食谱
     */
    @Transactional
    public void addExternalRecipe(ExternalRecipe externalRecipe) {
        access.requireEdit(externalRecipe.getRecipeId(), externalRecipe.getAddedBy());
        media.requireOwned(externalRecipe.getThumbnail(), externalRecipe.getAddedBy());
        var existing=externalRecipeMapper.findByRecipeId(externalRecipe.getRecipeId());
        if(existing.size()>=30) throw new com.familyrecipes.common.ApiException(400,"最多添加30个外部链接");
        normalizeLink(externalRecipe,existing.stream().mapToInt(l->l.getSortOrder()==null?0:l.getSortOrder()).max().orElse(-1)+1);
        externalRecipeMapper.insert(externalRecipe);
    }

    /** 只允许菜谱创建者修改单条外部做法的备注。 */
    @Transactional
    public void updateExternalLinkNote(Long recipeId, Long linkId, String notes, Long userId) {
        access.requireEdit(recipeId, userId);
        if (notes != null && notes.length() > 2000)
            throw new com.familyrecipes.common.ApiException(400, "备注最多2000字");
        ExternalRecipe link = externalRecipeMapper.findOwned(linkId, recipeId);
        if (link == null) throw new com.familyrecipes.common.ApiException(404, "做法链接不存在");
        externalRecipeMapper.updateNotes(linkId, recipeId, notes == null ? "" : notes.trim());
    }

    /** 只允许菜谱创建者修改单条饭店/外卖链接的备注。 */
    @Transactional
    public void updateRestaurantLinkNote(Long recipeId, Long linkId, String notes, Long userId) {
        access.requireEdit(recipeId, userId);
        if (notes != null && notes.length() > 2000)
            throw new com.familyrecipes.common.ApiException(400, "备注最多2000字");
        RestaurantLink link = restaurantLinkMapper.findOwned(linkId, recipeId);
        if (link == null) throw new com.familyrecipes.common.ApiException(404, "饭店链接不存在");
        restaurantLinkMapper.updateNotes(linkId, recipeId, notes == null ? "" : notes.trim());
    }

    /**
     * 记录烹饪（增加烹饪次数）
     */
    @Transactional
    public void recordCooking(Long recipeId, Long userId) {
        access.requireRead(recipeId, userId);
        recipeMapper.incrementCookedCount(recipeId);
    }

    /**
     * 获取最近常做的菜
     */
    public List<Recipe> getRecentlyCooked(int limit, Long viewerId) {
        if (limit < 1 || limit > 100) throw new com.familyrecipes.common.ApiException(400, "数量不合法");
        return recipeMapper.findRecentlyCooked(limit, viewerId);
    }

    /** 随手记一道菜：只保存菜名和一句备注，复用完整菜谱表，不要求做法和食材。 */
    @Transactional
    public Recipe quickCreate(String name, String note, Long kitchenId, Long userId) {
        if (name == null || name.isBlank() || name.length() > 100)
            throw new com.familyrecipes.common.ApiException(400, "菜名不能为空且最多100字");
        if (note != null && note.length() > 500)
            throw new com.familyrecipes.common.ApiException(400, "备注最多500字");
        if (kitchenId == null) throw new com.familyrecipes.common.ApiException(400, "请先选择厨房");
        var recipe = new Recipe();
        recipe.setName(name.trim());
        recipe.setDescription(note == null ? "" : note.trim());
        recipe.setCreatorId(userId);
        recipe.setKitchenId(kitchenId);
        recipe.setVisibility("group");
        return createRecipe(recipe, null, null, null, null, null);
    }

    /** 批量幂等设置收藏 / 会做状态，不会把原本已收藏的菜翻转取消。 */
    @Transactional
    public int batchSetFavorite(Long userId, List<Long> recipeIds, boolean favorited) {
        if (userId == null) throw new com.familyrecipes.common.ApiException(401, "请先登录");
        if (recipeIds == null || recipeIds.isEmpty() || recipeIds.size() > 100)
            throw new com.familyrecipes.common.ApiException(400, "每次最多批量操作 100 道菜谱");
        int updated = 0;
        for (Long recipeId : new LinkedHashSet<>(recipeIds)) {
            if (recipeId == null || !recipeMapper.isVisible(recipeId, userId)) continue;
            recipeMapper.lockById(recipeId);
            boolean exists = userFavoriteMapper.existsByUserAndRecipe(userId, recipeId) > 0;
            if (favorited && !exists) {
                userFavoriteMapper.insert(userId, recipeId);
                recipeMapper.incrementFavoriteCount(recipeId);
                db.update("""
                    INSERT IGNORE INTO recipe_favorite_notification(recipient_id,actor_id,recipe_id)
                    SELECT creator_id,?,id FROM recipe WHERE id=? AND creator_id<>?
                    """, userId, recipeId, userId);
            } else if (!favorited && exists) {
                userFavoriteMapper.delete(userId, recipeId);
                recipeMapper.decrementFavoriteCount(recipeId);
            }
            updated++;
        }
        return updated;
    }

    @Transactional
    public int batchSetKnown(Long userId, List<Long> recipeIds, boolean known) {
        if (userId == null) throw new com.familyrecipes.common.ApiException(401, "请先登录");
        if (recipeIds == null || recipeIds.isEmpty() || recipeIds.size() > 100)
            throw new com.familyrecipes.common.ApiException(400, "每次最多批量操作 100 道菜谱");
        int updated = 0;
        for (Long recipeId : new LinkedHashSet<>(recipeIds)) {
            if (recipeId == null || !recipeMapper.isVisible(recipeId, userId)) continue;
            if (known) db.update("INSERT IGNORE INTO recipe_cook(recipe_id,user_id,skill_level) VALUES(?,?,3)", recipeId, userId);
            else db.update("DELETE FROM recipe_cook WHERE recipe_id=? AND user_id=?", recipeId, userId);
            updated++;
        }
        return updated;
    }

    /**
     * 获取所有标签值
     */
    public List<String> getTagValues(String tagType, Long viewerId) {
        return recipeMapper.visibleTags(tagType, viewerId);
    }
}

