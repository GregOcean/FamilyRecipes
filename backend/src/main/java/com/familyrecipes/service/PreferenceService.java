package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.RecipeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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

  public record SharedProfile(SharedUser user, List<Preference> preferences, List<String> sharedGroups) {}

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
      LocalDateTime createdAt) {}

  public record Preference(
      Long id,
      String kind,
      Long ingredientId,
      String ingredientName,
      String note,
      Long recipeId,
      String recipeName,
      LocalDateTime createdAt) {}

  public static class Request {
    public String kind;
    public Long ingredientId;
    public String ingredientName;
    public String note;
    public Long recipeId;
  }

  private Preference row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new Preference(
        r.getLong("id"),
        r.getString("kind"),
        (Long) r.getObject("ingredient_id"),
        r.getString("ingredient_name"),
        r.getString("note"),
        (Long) r.getObject("recipe_id"),
        r.getString("recipe_name"),
        r.getTimestamp("created_at") == null ? null : r.getTimestamp("created_at").toLocalDateTime());
  }

  public List<Preference> list(Long userId) {
    requireUser(userId);
    return db.query(
        "SELECT * FROM user_preference WHERE user_id=? ORDER BY kind, updated_at DESC, id DESC",
        this::row,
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
    List<Preference> visible = new ArrayList<>();
    for (Preference preference : list(targetUserId)) {
      if (preference.recipeId() == null || intersects(relatedRecipeGroups(preference.recipeId()), groups)) {
        visible.add(preference);
      }
    }
    return new SharedProfile(users.get(0), visible, groupNames(groups));
  }

  /** 菜谱详情底部：只返回查看者与菜谱所属群共同群里的成员偏好。 */
  public List<SharedPreference> forRecipe(Long recipeId, Long viewerId) {
    requireUser(viewerId);
    access.requireRead(recipeId, viewerId);
    Set<Long> groups = relatedRecipeGroups(recipeId);
    groups.retainAll(viewerGroups(viewerId));
    if (groups.isEmpty()) return List.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
    List<Object> args = new ArrayList<>(groups);
    args.add(recipeId);
    return db.query(
        "SELECT p.id,p.user_id,u.username,u.avatar,p.kind,p.ingredient_id,p.ingredient_name,p.note,"
            + "p.recipe_id,p.recipe_name,p.created_at "
            + "FROM user_preference p JOIN user u ON u.id=p.user_id "
            + "WHERE p.user_id IN (SELECT DISTINCT gm.user_id FROM group_member gm WHERE gm.group_id IN ("
            + placeholders
            + ")) AND (p.recipe_id IS NULL OR p.recipe_id=?) "
            + "ORDER BY (p.recipe_id IS NULL),p.kind,p.updated_at DESC,p.id DESC",
        this::sharedRow,
        args.toArray());
  }

  private SharedPreference sharedRow(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    return new SharedPreference(
        r.getLong("id"),
        r.getLong("user_id"),
        r.getString("username"),
        r.getString("avatar"),
        r.getString("kind"),
        (Long) r.getObject("ingredient_id"),
        r.getString("ingredient_name"),
        r.getString("note"),
        (Long) r.getObject("recipe_id"),
        r.getString("recipe_name"),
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

  private Set<Long> relatedRecipeGroups(Long recipeId) {
    Set<Long> ids = new LinkedHashSet<>();
    Recipe recipe = recipes.findById(recipeId);
    if (recipe == null) return ids;
    if (recipe.getOwnerGroupId() != null) ids.add(recipe.getOwnerGroupId());
    if (recipe.getKitchenId() != null) {
      ids.addAll(
          db.queryForList(
              "SELECT group_id FROM kitchen WHERE id=?", Long.class, recipe.getKitchenId()));
    }
    String shared = recipe.getSharedGroupIds();
    if (shared != null && !shared.isBlank()) {
      try {
        for (Long id : json.readValue(shared, Long[].class)) {
          if (id != null) ids.add(id);
        }
      } catch (Exception ignored) {
        // Malformed legacy sharing data must not widen visibility.
      }
    }
    return ids;
  }

  private List<String> groupNames(Set<Long> groups) {
    if (groups.isEmpty()) return List.of();
    String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
    return db.queryForList(
        "SELECT name FROM group_chat WHERE id IN (" + placeholders + ") ORDER BY name",
        String.class,
        groups.toArray());
  }

  private boolean intersects(Set<Long> first, Set<Long> second) {
    return first.stream().anyMatch(second::contains);
  }

  @Transactional
  public Preference save(Request body, Long existingId, Long userId) {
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
      ingredientName = clean(names.get(0), 100);
    }
    String note = clean(body.note, 500);
    if (ingredientName.isBlank() && note.isBlank()) throw new ApiException(400, "请选择食材或填写说明");

    Long recipeId = body.recipeId;
    String recipeName = "";
    if (recipeId != null) {
      access.requireRead(recipeId, userId);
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
          db.queryForObject(
              "SELECT COUNT(*) FROM user_preference WHERE id=? AND user_id=?",
              Integer.class,
              existingId,
              userId);
      if (owned == null || owned == 0) throw new ApiException(404, "偏好不存在");
      db.update(
          "UPDATE user_preference SET kind=?,ingredient_id=?,ingredient_name=?,note=?,recipe_id=?,recipe_name=? WHERE id=? AND user_id=?",
          kind,
          ingredientId,
          ingredientName,
          note,
          recipeId,
          recipeName,
          existingId,
          userId);
      return find(existingId, userId);
    }

    // 同一食材 + 同一菜谱只保留一条，重复添加视为补充说明。
    if (!ingredientName.isBlank()) {
      var duplicate =
          db.queryForList(
              "SELECT id FROM user_preference WHERE user_id=? AND kind=? AND COALESCE(ingredient_id,0)=? AND COALESCE(recipe_id,0)=? AND (ingredient_id IS NOT NULL OR LOWER(TRIM(ingredient_name))=?) LIMIT 1",
              Long.class,
              userId,
              kind,
              ingredientId == null ? 0L : ingredientId,
              recipeId == null ? 0L : recipeId,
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
                  "INSERT INTO user_preference(user_id,kind,ingredient_id,ingredient_name,note,recipe_id,recipe_name) VALUES(?,?,?,?,?,?,?)",
                  java.sql.Statement.RETURN_GENERATED_KEYS);
          ps.setLong(1, userId);
          ps.setString(2, kind);
          ps.setObject(3, ingredientId);
          ps.setString(4, savedIngredientName);
          ps.setString(5, note);
          ps.setObject(6, recipeId);
          ps.setString(7, savedRecipeName);
          return ps;
        },
        key);
    return find(key.getKey().longValue(), userId);
  }

  @Transactional
  public void delete(Long id, Long userId) {
    requireUser(userId);
    if (db.update("DELETE FROM user_preference WHERE id=? AND user_id=?", id, userId) != 1)
      throw new ApiException(404, "偏好不存在");
  }

  private Preference find(Long id, Long userId) {
    return db.query(
            "SELECT * FROM user_preference WHERE id=? AND user_id=?", this::row, id, userId)
        .stream()
        .findFirst()
        .orElseThrow(() -> new ApiException(404, "偏好不存在"));
  }

  private String clean(String value, int max) {
    var text = value == null ? "" : value.trim();
    if (text.length() > max) throw new ApiException(400, "内容过长");
    return text;
  }

  private void requireUser(Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
  }
}
