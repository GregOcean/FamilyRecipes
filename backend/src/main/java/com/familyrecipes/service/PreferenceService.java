package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.RecipeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 个人口味偏好：喜欢的食材 / 忌口，可附自由说明并关联到某道菜谱。 */
@Service
public class PreferenceService {
  public static final String LIKE = "LIKE";
  public static final String AVOID = "AVOID";

  @Autowired JdbcTemplate db;
  @Autowired RecipeAccessService access;
  @Autowired RecipeMapper recipes;
  @Autowired ObjectMapper json;

  public record SharedUser(Long id, String username, String avatar) {}

  public record SharedGroup(Long id, String name) {}

  public record SharedTag(
      Long id,
      Long groupId,
      String groupName,
      Long targetUserId,
      Long authorId,
      String authorName,
      String text,
      LocalDateTime createdAt,
      boolean canDelete) {}

  public record SharedRecipe(Long id, String name, String coverImage, String reaction) {}

  public record SharedReactions(List<SharedRecipe> favorites, List<SharedRecipe> disliked, List<SharedRecipe> liked) {}

  public record SharedProfile(
      SharedUser user,
      List<Preference> preferences,
      List<SharedGroup> sharedGroups,
      SharedReactions reactions,
      List<SharedTag> tags) {}

  public record ProfileExtras(SharedReactions reactions, List<SharedTag> tags, List<SharedGroup> groups) {}

  public record SharedPreference(
      Long id,
      Long userId,
      String username,
      String avatar,
      String kind,
      Long ingredientId,
      String ingredientName,
      String note,
      Long recipeId,
      String recipeName,
      Long authorId,
      String authorName,
      Long groupId,
      String groupName,
      boolean canEdit,
      LocalDateTime createdAt) {}

  public record Preference(
      Long id,
      String kind,
      Long ingredientId,
      String ingredientName,
      String note,
      Long recipeId,
      String recipeName,
      Long authorId,
      String authorName,
      Long groupId,
      String groupName,
      boolean canEdit,
      LocalDateTime createdAt) {}

  public static class Request {
    public String kind;
    public Long ingredientId;
    public String ingredientName;
    public String note;
    public Long recipeId;
  }

  private Preference row(java.sql.ResultSet r, int n, Long viewerId) throws java.sql.SQLException {
    Long authorId = (Long) r.getObject("author_id");
    Long groupId = (Long) r.getObject("group_id");
    return new Preference(
        r.getLong("id"),
        r.getString("kind"),
        (Long) r.getObject("ingredient_id"),
        text(r.getString("ingredient_name")),
        text(r.getString("note")),
        (Long) r.getObject("recipe_id"),
        text(r.getString("recipe_name")),
        authorId,
        text(r.getString("author_name")),
        groupId,
        text(r.getString("group_name")),
        authorId == null || authorId.equals(viewerId),
        r.getTimestamp("created_at") == null ? null : r.getTimestamp("created_at").toLocalDateTime());
  }

  public List<Preference> list(Long userId) {
    return list(userId, userId);
  }

  private List<Preference> list(Long userId, Long viewerId) {
    requireUser(userId);
    return db.query(
        "SELECT p.*,u.username AS author_name,g.name AS group_name FROM user_preference p "
            + "LEFT JOIN user u ON u.id=p.author_id LEFT JOIN group_chat g ON g.id=p.group_id "
            + "WHERE p.user_id=? AND p.deleted_at IS NULL ORDER BY p.kind,p.updated_at DESC,p.id DESC",
        (r, n) -> row(r, n, viewerId),
        userId);
  }

  /** 另一个用户的主页：仅共同群成员可看，菜谱相关偏好还必须在共同群与菜谱群有交集。 */
  public SharedProfile sharedProfile(Long targetUserId, Long viewerId) {
    requireUser(viewerId);
    if (targetUserId == null) throw new ApiException(404, "用户不存在");
    Set<Long> groups = commonGroups(viewerId, targetUserId);
    if (groups.isEmpty()) throw new ApiException(404, "只有共同群成员可以查看偏好");
    var users =
        db.query(
            "SELECT id,username,avatar FROM user WHERE id=?",
            (r, n) -> new SharedUser(r.getLong("id"), r.getString("username"), r.getString("avatar")),
            targetUserId);
    if (users.isEmpty()) throw new ApiException(404, "用户不存在");
    List<Preference> preferences = list(targetUserId, viewerId);
    Set<Long> recipeIds = new LinkedHashSet<>();
    for (Preference preference : preferences) {
      if (preference.recipeId() != null) {
        recipeIds.add(preference.recipeId());
      }
    }
    Map<Long, Set<Long>> groupsByRecipe = relatedRecipeGroups(recipeIds);
    List<Preference> visible = new ArrayList<>();
    for (Preference preference : preferences) {
      if (preference.recipeId() == null
          || intersects(groupsByRecipe.getOrDefault(preference.recipeId(), Set.of()), groups)) {
        visible.add(preference);
      }
    }
    return new SharedProfile(
        users.get(0),
        visible,
        groupSummaries(groups),
        reactions(targetUserId, viewerId),
        tagsFor(targetUserId, groups, viewerId));
  }

  /** 自有主页的额外内容：收藏/踩过的菜，以及别人给自己贴的标签。 */
  public ProfileExtras profileExtras(Long userId) {
    requireUser(userId);
    Set<Long> groups = viewerGroups(userId);
    return new ProfileExtras(
        reactions(userId, userId), tagsFor(userId, groups, userId), groupSummaries(groups));
  }

  @Transactional
  public SharedTag addTag(Long targetUserId, Long groupId, String value, Long authorId) {
    requireUser(authorId);
    if (targetUserId == null || groupId == null) throw new ApiException(400, "标签信息不完整");
    String text = tagText(value);
    int authorMember =
        db.queryForObject(
            "SELECT COUNT(*) FROM group_member WHERE group_id=? AND user_id=?",
            Integer.class,
            groupId,
            authorId);
    int targetMember =
        db.queryForObject(
            "SELECT COUNT(*) FROM group_member WHERE group_id=? AND user_id=?",
            Integer.class,
            groupId,
            targetUserId);
    if (authorMember == 0 || targetMember == 0) throw new ApiException(404, "只有共同群成员可以贴标签");
    var existing =
        db.queryForList(
            "SELECT id FROM user_tag WHERE group_id=? AND target_user_id=? AND author_id=? AND text=? LIMIT 1",
            Long.class,
            groupId,
            targetUserId,
            authorId,
            text);
    if (!existing.isEmpty()) return tag(existing.get(0), authorId);
    db.update(
        "INSERT INTO user_tag(group_id,target_user_id,author_id,text) VALUES(?,?,?,?)",
        groupId,
        targetUserId,
        authorId,
        text);
    long tagId = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    if (targetUserId.longValue() != authorId.longValue()) {
      db.update(
          "INSERT IGNORE INTO user_tag_notification(recipient_id,actor_id,tag_id,group_id,tag_text) "
              + "VALUES(?,?,?,?,?)",
          targetUserId,
          authorId,
          tagId,
          groupId,
          text);
    }
    return tag(tagId, authorId);
  }

  @Transactional
  public void deleteTag(Long id, Long userId) {
    requireUser(userId);
    var rows =
        db.queryForList(
            "SELECT author_id,target_user_id FROM user_tag WHERE id=?", id);
    if (rows.isEmpty()) throw new ApiException(404, "标签不存在");
    Number author = (Number) rows.get(0).get("author_id");
    Number target = (Number) rows.get(0).get("target_user_id");
    if (author.longValue() != userId && target.longValue() != userId)
      throw new ApiException(404, "标签不存在");
    db.update("DELETE FROM user_tag WHERE id=?", id);
  }

  /** 菜谱详情底部：只返回查看者与菜谱所属群共同群里的成员偏好。 */
  public List<SharedPreference> forRecipe(Long recipeId, Long viewerId) {
    requireUser(viewerId);
    access.requireRead(recipeId, viewerId);
    Set<Long> groups = new LinkedHashSet<>(
        relatedRecipeGroups(Set.of(recipeId)).getOrDefault(recipeId, Set.of()));
    groups.retainAll(viewerGroups(viewerId));
    if (groups.isEmpty()) return List.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
    List<Object> args = new ArrayList<>(groups);
    args.add(recipeId);
    return db.query(
        "SELECT p.id,p.user_id,u.username,u.avatar,p.kind,p.ingredient_id,p.ingredient_name,p.note,"
            + "p.recipe_id,p.recipe_name,p.author_id,au.username AS author_name,p.group_id,g.name AS group_name,p.created_at "
            + "FROM user_preference p JOIN user u ON u.id=p.user_id "
            + "LEFT JOIN user au ON au.id=p.author_id LEFT JOIN group_chat g ON g.id=p.group_id "
            + "WHERE p.deleted_at IS NULL AND p.user_id IN (SELECT DISTINCT gm.user_id FROM group_member gm WHERE gm.group_id IN ("
            + placeholders
            + ")) AND (p.recipe_id IS NULL OR p.recipe_id=?) "
            + "ORDER BY (p.recipe_id IS NULL),p.kind,p.updated_at DESC,p.id DESC",
        (r, n) -> sharedRow(r, n, viewerId),
        args.toArray());
  }

  private SharedPreference sharedRow(java.sql.ResultSet r, int n, Long viewerId) throws java.sql.SQLException {
    Long authorId = (Long) r.getObject("author_id");
    return new SharedPreference(
        r.getLong("id"),
        r.getLong("user_id"),
        r.getString("username"),
        r.getString("avatar"),
        r.getString("kind"),
        (Long) r.getObject("ingredient_id"),
        text(r.getString("ingredient_name")),
        text(r.getString("note")),
        (Long) r.getObject("recipe_id"),
        text(r.getString("recipe_name")),
        authorId,
        text(r.getString("author_name")),
        (Long) r.getObject("group_id"),
        text(r.getString("group_name")),
        authorId != null && authorId.equals(viewerId),
        r.getTimestamp("created_at") == null
            ? null
            : r.getTimestamp("created_at").toLocalDateTime());
  }

  private Set<Long> commonGroups(Long first, Long second) {
    return new LinkedHashSet<>(
        db.queryForList(
            "SELECT DISTINCT a.group_id FROM group_member a JOIN group_member b ON b.group_id=a.group_id "
                + "WHERE a.user_id=? AND b.user_id=?",
            Long.class,
            first,
            second));
  }

  private Set<Long> viewerGroups(Long viewerId) {
    return new LinkedHashSet<>(
        db.queryForList("SELECT DISTINCT group_id FROM group_member WHERE user_id=?", Long.class, viewerId));
  }

  /** 批量计算菜谱关联的群，避免共享主页为每条偏好各查一次菜谱和厨房。 */
  private Map<Long, Set<Long>> relatedRecipeGroups(Collection<Long> recipeIds) {
    if (recipeIds == null || recipeIds.isEmpty()) return Map.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(recipeIds.size(), "?"));
    List<Map<String, Object>> rows =
        db.queryForList(
            "SELECT id,owner_group_id,kitchen_id,shared_group_ids FROM recipe WHERE id IN ("
                + placeholders
                + ")",
            recipeIds.toArray());

    Map<Long, Set<Long>> result = new HashMap<>();
    Set<Long> kitchenIds = new LinkedHashSet<>();
    for (Map<String, Object> row : rows) {
      long recipeId = ((Number) row.get("id")).longValue();
      Set<Long> groups = result.computeIfAbsent(recipeId, ignored -> new LinkedHashSet<>());
      if (row.get("owner_group_id") != null) {
        groups.add(((Number) row.get("owner_group_id")).longValue());
      }
      if (row.get("kitchen_id") != null) {
        kitchenIds.add(((Number) row.get("kitchen_id")).longValue());
      }
      Object shared = row.get("shared_group_ids");
      if (shared != null && !shared.toString().isBlank()) {
        try {
          for (Long id : json.readValue(shared.toString(), Long[].class)) {
            if (id != null) groups.add(id);
          }
        } catch (Exception ignored) {
          // Malformed legacy sharing data must not widen visibility.
        }
      }
    }

    if (!kitchenIds.isEmpty()) {
      String kitchenPlaceholders =
          String.join(",", java.util.Collections.nCopies(kitchenIds.size(), "?"));
      Map<Long, Long> kitchenGroups = new HashMap<>();
      for (Map<String, Object> kitchen :
          db.queryForList(
              "SELECT id,group_id FROM kitchen WHERE id IN (" + kitchenPlaceholders + ")",
              kitchenIds.toArray())) {
        kitchenGroups.put(
            ((Number) kitchen.get("id")).longValue(),
            ((Number) kitchen.get("group_id")).longValue());
      }
      for (Map<String, Object> row : rows) {
        if (row.get("kitchen_id") != null) {
          Long groupId = kitchenGroups.get(((Number) row.get("kitchen_id")).longValue());
          if (groupId != null) {
            result
                .computeIfAbsent(((Number) row.get("id")).longValue(), ignored -> new LinkedHashSet<>())
                .add(groupId);
          }
        }
      }
    }
    return result;
  }

  private List<SharedGroup> groupSummaries(Set<Long> groups) {
    if (groups.isEmpty()) return List.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
    return db.query(
        "SELECT id,name FROM group_chat WHERE id IN (" + placeholders + ") ORDER BY name",
        (r, n) -> new SharedGroup(r.getLong("id"), r.getString("name")),
        groups.toArray());
  }

  private SharedReactions reactions(Long targetUserId, Long viewerId) {
    List<SharedRecipe> favorites =
        recipes.findFavoritesVisibleTo(targetUserId, viewerId).stream()
            .map(r -> new SharedRecipe(r.getId(), r.getName(), r.getCoverImage(), "FAVORITE"))
            .toList();
    List<SharedRecipe> disliked =
        recipes.findDislikesVisibleTo(targetUserId, viewerId).stream()
            .map(r -> new SharedRecipe(r.getId(), r.getName(), r.getCoverImage(), "DISLIKE"))
            .toList();
    List<SharedRecipe> liked =
        recipes.findLikesVisibleTo(targetUserId, viewerId).stream()
            .map(r -> new SharedRecipe(r.getId(), r.getName(), r.getCoverImage(), "LIKE"))
            .toList();
    return new SharedReactions(favorites, disliked, liked);
  }

  private List<SharedTag> tagsFor(Long targetUserId, Set<Long> groups, Long viewerId) {
    if (groups.isEmpty()) return List.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
    List<Object> args = new ArrayList<>(groups);
    args.add(targetUserId);
    return db.query(
        "SELECT t.id,t.group_id,g.name AS group_name,t.target_user_id,t.author_id,u.username AS author_name,"
            + "t.text,t.created_at FROM user_tag t JOIN group_chat g ON g.id=t.group_id "
            + "JOIN user u ON u.id=t.author_id WHERE t.group_id IN (" + placeholders + ") "
            + "AND t.target_user_id=? ORDER BY t.created_at DESC,t.id DESC",
        (r, n) -> new SharedTag(
            r.getLong("id"),
            r.getLong("group_id"),
            r.getString("group_name"),
            r.getLong("target_user_id"),
            r.getLong("author_id"),
            r.getString("author_name"),
            r.getString("text"),
            r.getTimestamp("created_at") == null ? null : r.getTimestamp("created_at").toLocalDateTime(),
            r.getLong("author_id") == viewerId || r.getLong("target_user_id") == viewerId),
        args.toArray());
  }

  private SharedTag tag(Long id, Long viewerId) {
    return db.query(
        "SELECT t.id,t.group_id,g.name AS group_name,t.target_user_id,t.author_id,u.username AS author_name,"
            + "t.text,t.created_at FROM user_tag t JOIN group_chat g ON g.id=t.group_id "
            + "JOIN user u ON u.id=t.author_id WHERE t.id=?",
        (r, n) -> new SharedTag(
            r.getLong("id"),
            r.getLong("group_id"),
            r.getString("group_name"),
            r.getLong("target_user_id"),
            r.getLong("author_id"),
            r.getString("author_name"),
            r.getString("text"),
            r.getTimestamp("created_at") == null ? null : r.getTimestamp("created_at").toLocalDateTime(),
            r.getLong("author_id") == viewerId || r.getLong("target_user_id") == viewerId),
        id).stream().findFirst().orElseThrow(() -> new ApiException(404, "标签不存在"));
  }

  private String tagText(String value) {
    String text = value == null ? "" : value.trim().replaceAll("\\s+", " ");
    if (text.isEmpty()) throw new ApiException(400, "标签不能为空");
    if (text.codePointCount(0, text.length()) > 40) throw new ApiException(400, "标签过长");
    java.util.regex.Matcher matcher =
        java.util.regex.Pattern.compile("(\\p{IsHan})|(\\p{L}\\p{N}+)").matcher(text);
    int units = 0;
    while (matcher.find()) if (++units > 10) throw new ApiException(400, "标签最多 10 个字或单词");
    if (units == 0) throw new ApiException(400, "标签不能为空");
    return text;
  }

  private boolean intersects(Set<Long> first, Set<Long> second) {
    return first.stream().anyMatch(second::contains);
  }

  @Transactional
  public Preference save(Request body, Long existingId, Long userId) {
    return saveInternal(body, existingId, userId, null, null, false);
  }

  @Transactional
  public Preference saveForMember(
      Request body, Long existingId, Long targetUserId, Long groupId, Long managerId) {
    requireManager(groupId, managerId);
    requireMember(groupId, targetUserId);
    Preference saved = saveInternal(body, existingId, targetUserId, managerId, groupId, true);
    return new Preference(
        saved.id(), saved.kind(), saved.ingredientId(), saved.ingredientName(), saved.note(),
        saved.recipeId(), saved.recipeName(), saved.authorId(), saved.authorName(),
        saved.groupId(), saved.groupName(), true, saved.createdAt());
  }

  public List<Preference> memberPreferences(Long groupId, Long targetUserId, Long managerId) {
    requireManager(groupId, managerId);
    requireMember(groupId, targetUserId);
    return list(targetUserId, managerId);
  }

  @Transactional
  public void deleteForMember(Long id, Long targetUserId, Long groupId, Long managerId) {
    requireManager(groupId, managerId);
    requireMember(groupId, targetUserId);
    if (db.update(
            "UPDATE user_preference SET deleted_at=NOW() WHERE id=? AND user_id=? AND author_id=? AND group_id=? AND deleted_at IS NULL",
            id,
            targetUserId,
            managerId,
            groupId)
        != 1) throw new ApiException(404, "只能删除自己代记的偏好");
  }

  private Preference saveInternal(
      Request body,
      Long existingId,
      Long userId,
      Long authorId,
      Long groupId,
      boolean managerWrite) {
    requireUser(userId);
    if (body == null) throw new ApiException(400, "偏好内容不能为空");
    var kind = body.kind == null ? "" : body.kind.trim().toUpperCase(java.util.Locale.ROOT);
    if (!kind.equals(LIKE) && !kind.equals(AVOID)) throw new ApiException(400, "偏好类型不合法");

    Long ingredientId = body.ingredientId;
    String ingredientName = clean(body.ingredientName, 100);
    if (ingredientId != null) {
      var names =
          db.query(
              "SELECT name FROM ingredient WHERE id=?",
              (rs, n) -> rs.getString(1),
              ingredientId);
      if (names.isEmpty()) throw new ApiException(400, "食材不存在");
      // Keep the label the client searched/typed (Chinese or English). The canonical
      // ingredient name is only a fallback when the caller did not send a label.
      if (ingredientName.isBlank()) ingredientName = clean(names.get(0), 100);
    }
    String note = clean(body.note, 500);
    if (ingredientName.isBlank() && note.isBlank()) throw new ApiException(400, "请选择食材或填写说明");

    Long actorId = authorId == null ? userId : authorId;
    Long recipeId = body.recipeId;
    String recipeName = "";
    if (recipeId != null) {
      access.requireRead(recipeId, actorId);
      var names =
          db.query(
              "SELECT name FROM recipe WHERE id=?",
              (rs, n) -> rs.getString(1),
              recipeId);
      if (names.isEmpty()) throw new ApiException(400, "菜谱不存在");
      recipeName = clean(names.get(0), 200);
    }

    if (existingId != null) {
      var owned =
          managerWrite
              ? db.queryForObject(
                  "SELECT COUNT(*) FROM user_preference WHERE id=? AND user_id=? AND author_id=? AND group_id=? AND deleted_at IS NULL",
                  Integer.class,
                  existingId,
                  userId,
                  authorId,
                  groupId)
              : db.queryForObject(
                  "SELECT COUNT(*) FROM user_preference WHERE id=? AND user_id=? AND deleted_at IS NULL",
                  Integer.class,
                  existingId,
                  userId);
      if (owned == null || owned == 0) throw new ApiException(404, "偏好不存在");
      if (managerWrite) {
        db.update(
            "UPDATE user_preference SET kind=?,ingredient_id=?,ingredient_name=?,note=?,recipe_id=?,recipe_name=?,author_id=?,group_id=?,deleted_at=NULL WHERE id=? AND user_id=?",
            kind,
            ingredientId,
            ingredientName,
            note,
            recipeId,
            recipeName,
            authorId,
            groupId,
            existingId,
            userId);
      } else {
        db.update(
            "UPDATE user_preference SET kind=?,ingredient_id=?,ingredient_name=?,note=?,recipe_id=?,recipe_name=?,author_id=NULL,group_id=NULL,deleted_at=NULL WHERE id=? AND user_id=?",
            kind,
            ingredientId,
            ingredientName,
            note,
            recipeId,
            recipeName,
            existingId,
            userId);
      }
      return find(existingId, userId);
    }

    // 同一记录人 + 同一食材 + 同一菜谱只保留一条，重复添加视为补充说明。
    if (!ingredientName.isBlank()) {
      var duplicate =
          db.queryForList(
              "SELECT id FROM user_preference WHERE user_id=? AND kind=? AND COALESCE(ingredient_id,0)=? AND COALESCE(recipe_id,0)=? "
                  + "AND COALESCE(author_id,0)=? AND COALESCE(group_id,0)=? AND deleted_at IS NULL "
                  + "AND (ingredient_id IS NOT NULL OR LOWER(TRIM(ingredient_name))=?) LIMIT 1",
              Long.class,
              userId,
              kind,
              ingredientId == null ? 0L : ingredientId,
              recipeId == null ? 0L : recipeId,
              authorId == null ? 0L : authorId,
              groupId == null ? 0L : groupId,
              ingredientName.toLowerCase(java.util.Locale.ROOT));
      if (!duplicate.isEmpty()) {
        db.update(
            "UPDATE user_preference SET note=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
            note,
            duplicate.get(0));
        return find(duplicate.get(0), userId);
      }
    }

    final String savedIngredientName = ingredientName;
    final String savedRecipeName = recipeName;
    var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
    db.update(
        c -> {
          var ps =
              c.prepareStatement(
                  "INSERT INTO user_preference(user_id,author_id,group_id,kind,ingredient_id,ingredient_name,note,recipe_id,recipe_name) VALUES(?,?,?,?,?,?,?,?,?)",
                  java.sql.Statement.RETURN_GENERATED_KEYS);
          ps.setLong(1, userId);
          ps.setObject(2, authorId);
          ps.setObject(3, groupId);
          ps.setString(4, kind);
          ps.setObject(5, ingredientId);
          ps.setString(6, savedIngredientName);
          ps.setString(7, note);
          ps.setObject(8, recipeId);
          ps.setString(9, savedRecipeName);
          return ps;
        },
        key);
    return find(key.getKey().longValue(), userId);
  }

  private void requireManager(Long groupId, Long managerId) {
    requireUser(managerId);
    if (groupId == null) throw new ApiException(400, "请选择群组");
    var rows =
        db.queryForList(
            "SELECT manager_id,allow_member_preferences FROM group_chat WHERE id=?", groupId);
    if (rows.isEmpty()) throw new ApiException(404, "群组不存在");
    Number manager = (Number) rows.get(0).get("manager_id");
    if (manager == null || manager.longValue() != managerId.longValue())
      throw new ApiException(403, "只有群主可以代成员记录");
    Object allow = rows.get(0).get("allow_member_preferences");
    boolean enabled =
        allow == null
            || (allow instanceof Boolean
                ? (Boolean) allow
                : ((Number) allow).intValue() != 0);
    if (!enabled) throw new ApiException(403, "群主已关闭代成员记录");
  }

  private void requireMember(Long groupId, Long userId) {
    if (userId == null) throw new ApiException(400, "请选择群成员");
    int count =
        db.queryForObject(
            "SELECT COUNT(*) FROM group_member WHERE group_id=? AND user_id=?",
            Integer.class,
            groupId,
            userId);
    if (count == 0) throw new ApiException(404, "该用户不在群组中");
  }

  @Transactional
  public void delete(Long id, Long userId) {
    requireUser(userId);
    if (db.update("UPDATE user_preference SET deleted_at=NOW() WHERE id=? AND user_id=? AND deleted_at IS NULL", id, userId) != 1)
      throw new ApiException(404, "偏好不存在");
  }

  private Preference find(Long id, Long userId) {
    return db.query(
            "SELECT p.*,u.username AS author_name,g.name AS group_name FROM user_preference p "
                + "LEFT JOIN user u ON u.id=p.author_id LEFT JOIN group_chat g ON g.id=p.group_id "
                + "WHERE p.id=? AND p.user_id=? AND p.deleted_at IS NULL",
            (r, n) -> row(r, n, userId),
            id,
            userId)
        .stream()
        .findFirst()
        .orElseThrow(() -> new ApiException(404, "偏好不存在"));
  }

  private String clean(String value, int max) {
    var text = value == null ? "" : value.trim();
    if (text.length() > max) throw new ApiException(400, "内容过长");
    return text;
  }

  /** API clients treat these labels as non-null strings; NULL breaks their parsers. */
  private static String text(String value) {
    return value == null ? "" : value;
  }

  private void requireUser(Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
  }
}
