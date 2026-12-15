package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.FriendshipMapper;
import com.familyrecipes.mapper.RecipeMapper;
import com.familyrecipes.mapper.GroupChatMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class RecipeAccessService {
    @Autowired private RecipeMapper recipes;
    @Autowired private GroupChatMapper groups;
    @Autowired private FriendshipMapper friendships;
    @Autowired private ObjectMapper json;
    @Autowired private KitchenService kitchens;
    @Value("${app.catalog.admin-user-id:0}") private long adminUserId;

    void setSocialMappers(FriendshipMapper friendships, GroupChatMapper groups) {
        this.friendships = friendships;
        this.groups = groups;
    }

    void setRecipeMapper(RecipeMapper recipes) {
        this.recipes = recipes;
    }

    public void requireRead(Long id, Long userId) {
        if (!recipes.isVisible(id, userId)) throw new ApiException(404, "菜谱不存在");
    }

    /**
     * 店铺/饭店/外卖链接不在「公开菜谱广场」对陌生人裸露；
     * 但创建者本人、好友、同群成员，以及通过主动分享（发给好友/发到群聊/菜单分享）获得该菜谱的用户均可查看完整内容。
     */
    public boolean canViewRestaurantLinks(Recipe recipe, Long viewerId) {
        if (recipe == null || viewerId == null || recipe.getCreatorId() == null) return false;
        Long creatorId = recipe.getCreatorId();
        if (viewerId.equals(creatorId)) return true;
        if (friendships != null && friendships.isFriend(creatorId, viewerId)) return true;
        if (groups != null && groups.sharesAnyGroup(creatorId, viewerId)) return true;
        return recipe.getId() != null && recipes != null && recipes.isActivelySharedTo(recipe.getId(), viewerId);
    }
    public Recipe requireEdit(Long id, Long userId) {
        Recipe recipe = recipes.lockById(id);
        if (recipe == null || userId == null || !userId.equals(recipe.getCreatorId()))
            throw new ApiException(404, "菜谱不存在或无权修改");
        return recipe;
    }
    public boolean isAdmin(Long userId) {
        return userId != null && adminUserId > 0 && userId == adminUserId;
    }
    public boolean canDelete(Recipe recipe, Long userId) {
        return recipe != null && userId != null
            && (userId.equals(recipe.getCreatorId()) || isAdmin(userId));
    }
    public Recipe requireDelete(Long id, Long userId) {
        Recipe recipe = recipes.lockById(id);
        if (!canDelete(recipe, userId))
            throw new ApiException(404, "菜谱不存在或无权删除");
        return recipe;
    }
    public void validateSharing(Recipe recipe) {
        if(recipe.getKitchenId()!=null) recipe.setOwnerGroupId(kitchens.requireMember(recipe.getKitchenId(),recipe.getCreatorId()).getGroupId());
        if (recipe.getName() == null || recipe.getName().isBlank() || recipe.getName().length() > 100)
            throw new ApiException(400, "菜名不能为空且最多100字");
        if (recipe.getVisibility() == null) recipe.setVisibility("public");
        if (!Set.of("public", "private", "group").contains(recipe.getVisibility()))
            throw new ApiException(400, "菜谱仅支持公开、仅自己可见或群组可见，请更新应用并重新选择");
        if ("private".equals(recipe.getVisibility())) {
            recipe.setSharedGroupIds("[]");
            return;
        }
        try {
            List<Long> ids = recipe.getSharedGroupIds() == null ? List.of() :
                json.readValue(recipe.getSharedGroupIds(), new TypeReference<List<Long>>() {});
            if (ids == null || ids.size() > 100) throw new ApiException(400, "共享群组不合法");
            Set<Long> all = new HashSet<>(ids);
            if (recipe.getOwnerGroupId() != null) all.add(recipe.getOwnerGroupId());
            for (Long id : all) {
                if (id == null || !groups.isGroupMember(id, recipe.getCreatorId()))
                    throw new ApiException(403, "不能分享至未加入的群组");
            }
            recipe.setSharedGroupIds(json.writeValueAsString(new LinkedHashSet<>(ids)));
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(400, "共享群组格式不合法"); }
    }
}
