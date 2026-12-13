package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.common.PageResult;
import com.familyrecipes.entity.Kitchen;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.mapper.RecipeMapper;
import com.familyrecipes.mapper.UserRecipeLikeMapper;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 菜谱“喜欢”：独立于五角星收藏，并支持按家庭群成员聚合。 */
@Service
public class RecipeLikeService {
  @Autowired private UserRecipeLikeMapper likes;
  @Autowired private RecipeMapper recipes;
  @Autowired private RecipeAccessService access;
  @Autowired private KitchenService kitchens;
  @Autowired private GroupChatMapper groups;

  public static class GroupLikeMember {
    private Long id;
    private String username;
    private String avatar;
    private String nickname;
    private Long likeCount;
    private Boolean liked;

    public GroupLikeMember() {}

    public GroupLikeMember(Long id, String username, String avatar, String nickname, Long likeCount) {
      this.id = id;
      this.username = username;
      this.avatar = avatar;
      this.nickname = nickname;
      this.likeCount = likeCount;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getAvatar() { return avatar; }
    public void setAvatar(String avatar) { this.avatar = avatar; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public Long getLikeCount() { return likeCount; }
    public void setLikeCount(Long likeCount) { this.likeCount = likeCount; }
    public Boolean getLiked() { return liked; }
    public void setLiked(Boolean liked) { this.liked = liked; }
  }

  public boolean isLiked(Long userId, Long recipeId) {
    return userId != null && likes.exists(userId, recipeId) > 0;
  }

  public void markLiked(List<Recipe> list, Long viewerId) {
    if (viewerId == null || list == null || list.isEmpty()) return;
    List<Long> ids = list.stream().map(Recipe::getId).filter(java.util.Objects::nonNull).toList();
    if (ids.isEmpty()) return;
    Set<Long> liked = new HashSet<>(likes.findRecipeIdsByUserAndRecipeIds(viewerId, ids));
    list.forEach(recipe -> recipe.setIsLiked(liked.contains(recipe.getId())));
  }

  @Transactional
  public boolean toggle(Long userId, Long recipeId) {
    recipes.lockById(recipeId);
    access.requireRead(recipeId, userId);
    if (likes.exists(userId, recipeId) > 0) {
      likes.delete(userId, recipeId);
      recipes.decrementLikeCount(recipeId);
      return false;
    }
    likes.insert(userId, recipeId);
    recipes.incrementLikeCount(recipeId);
    return true;
  }

  public PageResult<Recipe> myLikes(Long userId, Integer pageNum, Integer pageSize) {
    int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
    int size = pageSize == null || pageSize < 1 || pageSize > 100 ? 20 : pageSize;
    long total = recipes.countLikesVisibleTo(userId, userId);
    int offset = (page - 1) * size;
    List<Recipe> list = offset >= total
        ? List.of()
        : recipes.findLikesVisibleToPage(userId, userId, offset, size);
    return new PageResult<>(list, total, page, size);
  }

  /** 当前厨房所在家庭群中，有可见喜欢菜谱的成员（若当前为私人厨房，则聚合所有共同家庭群成员）。 */
  public List<GroupLikeMember> groupMembers(Long kitchenId, Long viewerId) {
    if (kitchenId == null) throw new ApiException(400, "请先选择厨房");
    Kitchen kitchen = kitchens.requireMember(kitchenId, viewerId);
    var group = groups.getGroupById(kitchen.getGroupId());
    if (group != null && Boolean.TRUE.equals(group.getPersonal())) {
      return likes.allSharedGroupMembersWithLikes(viewerId);
    }
    return likes.groupMembers(kitchen.getGroupId(), viewerId);
  }

  /** 获取当前用户可标记「爱吃」的全部家庭成员（包含自己与所有同群家人，批量标记与私人厨房均可使用）。 */
  public List<GroupLikeMember> familyMembers(Long kitchenId, Long viewerId) {
    if (viewerId == null) throw new ApiException(401, "请先登录");
    if (kitchenId != null) {
      Kitchen kitchen = kitchens.requireMember(kitchenId, viewerId);
      var group = groups.getGroupById(kitchen.getGroupId());
      if (group != null && !Boolean.TRUE.equals(group.getPersonal())) {
        return likes.membersWithLike(kitchen.getGroupId(), 0L);
      }
    }
    return likes.allFamilyMembers(viewerId);
  }

  /** 家庭群里每位成员对这道菜是否「爱吃」，用于代家人标记（私人厨房下自动展示全部同群家人）。 */
  public List<GroupLikeMember> likeMembers(Long kitchenId, Long recipeId, Long viewerId) {
    if (kitchenId == null) throw new ApiException(400, "请先选择厨房");
    access.requireRead(recipeId, viewerId);
    Kitchen kitchen = kitchens.requireMember(kitchenId, viewerId);
    var group = groups.getGroupById(kitchen.getGroupId());
    if (group != null && Boolean.TRUE.equals(group.getPersonal())) {
      return likes.allFamilyMembersWithLike(viewerId, recipeId);
    }
    return likes.membersWithLike(kitchen.getGroupId(), recipeId);
  }

  /** 代同家庭群的成员标记/取消「爱吃」，让首页可以按他/她过滤。 */
  @Transactional
  public boolean toggleFor(Long actor, Long recipeId, Long target, boolean liked) {
    if (target == null) throw new ApiException(400, "请选择要标记的家人");
    if (target.equals(actor)) throw new ApiException(400, "自己的口味请直接点喜欢");
    access.requireRead(recipeId, actor);
    if (likes.sharedGroups(actor, target) == 0)
      throw new ApiException(403, "只能标记同一家庭群里的成员");
    recipes.lockById(recipeId);
    if (!liked) {
      if (likes.delete(target, recipeId) > 0) recipes.decrementLikeCount(recipeId);
      return false;
    }
    if (likes.insert(target, recipeId) > 0) recipes.incrementLikeCount(recipeId);
    return true;
  }

  /** 批量给一组菜谱设置一位或多位家人（含本人）「爱吃 / 取消爱吃」，幂等不翻转。 */
  @Transactional
  public int batchLikeFor(Long actor, List<Long> recipeIds, List<Long> targetUserIds, boolean liked) {
    if (actor == null) throw new ApiException(401, "请先登录");
    if (recipeIds == null || recipeIds.isEmpty() || recipeIds.size() > 100)
      throw new ApiException(400, "每次最多批量操作 100 道菜谱");
    if (targetUserIds == null || targetUserIds.isEmpty() || targetUserIds.size() > 30)
      throw new ApiException(400, "请选择要标记的成员");
    Set<Long> uniqueTargets = new java.util.LinkedHashSet<>(targetUserIds);
    for (Long target : uniqueTargets) {
      if (target == null) throw new ApiException(400, "成员参数不合法");
      if (!target.equals(actor) && likes.sharedGroups(actor, target) == 0)
        throw new ApiException(403, "只能标记自己或同一家庭群里的成员");
    }
    int updated = 0;
    for (Long recipeId : new java.util.LinkedHashSet<>(recipeIds)) {
      if (recipeId == null || !recipes.isVisible(recipeId, actor)) continue;
      recipes.lockById(recipeId);
      for (Long target : uniqueTargets) {
        if (liked) {
          if (likes.insert(target, recipeId) > 0) recipes.incrementLikeCount(recipeId);
        } else {
          if (likes.delete(target, recipeId) > 0) recipes.decrementLikeCount(recipeId);
        }
      }
      updated++;
    }
    return updated;
  }

  /** 过滤条件必须限定在当前厨房的家庭群内（私人厨房下允许筛选同群家人），避免借 likedBy 探测陌生人。 */
  public void validateLikedBy(Long kitchenId, Long likedByUserId, Long viewerId) {
    if (likedByUserId == null) return;
    if (kitchenId == null) throw new ApiException(400, "按成员筛选时必须指定厨房");
    Kitchen kitchen = kitchens.requireMember(kitchenId, viewerId);
    var group = groups.getGroupById(kitchen.getGroupId());
    if (group != null && Boolean.TRUE.equals(group.getPersonal())) {
      if (!likedByUserId.equals(viewerId) && likes.sharedGroups(viewerId, likedByUserId) == 0)
        throw new ApiException(404, "该成员不在你的家庭群");
      return;
    }
    if (!groups.isGroupMember(kitchen.getGroupId(), likedByUserId))
      throw new ApiException(404, "该成员不在当前家庭群");
  }
}
