package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.CookingStep;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.entity.RecipeImage;
import com.familyrecipes.entity.RecipeIngredient;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 菜谱公开快照。
 *
 * <p>分享是创建者/可见者主动发起的动作。链接里保存的是生成当时的副本，不继承群成员权限，
 * 也不会因为原菜谱后续编辑而变化；链接默认 30 天过期，删除菜谱时随菜谱失效。
 */
@Service
public class RecipeShareService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final DateTimeFormatter SHARED_AT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
  private static final int SHARE_DAYS = 30;

  @Autowired JdbcTemplate db;
  @Autowired ObjectMapper json;
  @Autowired RecipeService recipes;
  @Autowired RecipeAccessService access;
  @Autowired MediaService media;

  public static class Share {
    public String token;
    public String path;

    public Share(String token) {
      this.token = token;
      this.path = "/r/" + token;
    }
  }

  public static class IngredientLine {
    public String name;
    public String amount;

    public IngredientLine() {}

    public IngredientLine(String name, String amount) {
      this.name = name;
      this.amount = amount;
    }
  }

  public static class StepLine {
    public Integer number;
    public String description;
    public String image;

    public StepLine() {}

    public StepLine(Integer number, String description) {
      this(number, description, null);
    }

    public StepLine(Integer number, String description, String image) {
      this.number = number;
      this.description = description;
      this.image = image;
    }
  }

  /** 存在 recipe_share.payload 里的不可变快照。 */
  public static class Snapshot {
    public String name;
    public String description;
    public String coverImage;
    public String sharedAt;
    public Integer cookingTime;
    public Integer difficulty;
    public Integer servings;
    public List<IngredientLine> ingredients = List.of();
    public List<StepLine> steps = List.of();
  }

  /** 公开页/API 看到的字段；coverUrl 会把本地上传图改写成免登录 token 地址。 */
  public static class PublicView {
    public String name;
    public String description;
    public String coverUrl;
    public String sharedAt;
    public Integer cookingTime;
    public Integer difficulty;
    public Integer servings;
    public List<IngredientLine> ingredients = List.of();
    public List<StepLine> steps = List.of();
  }

  @Transactional
  public Share share(Long recipeId, Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
    access.requireRead(recipeId, userId);

    List<String> existing =
        db.query(
            "SELECT token FROM recipe_share WHERE recipe_id=? AND created_by=?"
                + " AND revoked_at IS NULL AND expires_at>NOW() ORDER BY id DESC LIMIT 1",
            (rs, n) -> rs.getString(1),
            recipeId,
            userId);
    if (!existing.isEmpty()) return new Share(existing.get(0));

    Recipe recipe = recipes.getRecipeDetail(recipeId, userId);
    if (recipe == null) throw new ApiException(404, "菜谱不存在");
    String payload;
    try {
      payload = json.writeValueAsString(snapshot(recipe));
    } catch (Exception e) {
      throw new ApiException(500, "分享内容生成失败", e);
    }

    for (int attempt = 0; attempt < 5; attempt++) {
      String token = randomToken();
      try {
        db.update(
            "INSERT INTO recipe_share(recipe_id,created_by,token,payload,expires_at) "
                + "VALUES(?,?,?,?,TIMESTAMPADD(DAY,?,NOW()))",
            recipeId,
            userId,
            token,
            payload,
            SHARE_DAYS);
        return new Share(token);
      } catch (org.springframework.dao.DuplicateKeyException ignored) {
        // Token collision is practically impossible; retry with a new one.
      }
    }
    throw new ApiException(500, "分享链接生成失败，请稍后重试");
  }

  public PublicView view(String token) {
    Snapshot snapshot = load(token);
    PublicView view = new PublicView();
    view.name = snapshot.name;
    view.description = snapshot.description;
    view.sharedAt = snapshot.sharedAt;
    view.cookingTime = snapshot.cookingTime;
    view.difficulty = snapshot.difficulty;
    view.servings = snapshot.servings;
    view.ingredients = snapshot.ingredients == null ? List.of() : snapshot.ingredients;
    List<StepLine> publicSteps = new ArrayList<>();
    if (snapshot.steps != null) {
      for (int index = 0; index < snapshot.steps.size(); index++) {
        StepLine step = snapshot.steps.get(index);
        if (step == null) continue;
        Integer number = step.number == null ? index + 1 : step.number;
        publicSteps.add(
            new StepLine(
                number,
                step.description,
                publicStepImageUrl(token, number, step.image)));
      }
    }
    view.steps = List.copyOf(publicSteps);
    view.coverUrl = publicCoverUrl(token, snapshot.coverImage);
    return view;
  }

  /** 只允许读取快照里记录的那张本地图片，不暴露任意文件。 */
  public Path cover(String token) {
    Snapshot snapshot = load(token);
    return media.readPublicUrl(snapshot.coverImage);
  }

  /** 某一步骤的本地图片；外部图片由页面直接引用，不经过这里。 */
  public Path stepImage(String token, int number) {
    Snapshot snapshot = load(token);
    if (snapshot.steps != null) {
      for (StepLine step : snapshot.steps) {
        if (step != null && step.number != null && step.number == number) {
          return media.readPublicUrl(step.image);
        }
      }
    }
    throw new ApiException(404, "步骤图片不存在或不可访问");
  }

  /** 撤销当前用户在这道菜谱下创建的所有有效链接。 */
  public boolean revoke(Long recipeId, Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
    return db.update(
            "UPDATE recipe_share SET revoked_at=NOW() WHERE recipe_id=? AND created_by=?"
                + " AND revoked_at IS NULL",
            recipeId,
            userId)
        > 0;
  }

  private Snapshot load(String token) {
    if (token == null || !token.matches("[0-9a-f]{32}")) {
      throw new ApiException(404, "分享链接不存在或已失效");
    }
    List<Snapshot> rows =
        db.query(
            "SELECT payload FROM recipe_share WHERE token=? AND revoked_at IS NULL AND expires_at>NOW()",
            (rs, n) -> {
              try {
                return json.readValue(rs.getString(1), Snapshot.class);
              } catch (Exception e) {
                throw new ApiException(500, "分享内容读取失败", e);
              }
            },
            token);
    if (rows.isEmpty()) throw new ApiException(404, "分享链接不存在或已失效");
    return rows.get(0);
  }

  private Snapshot snapshot(Recipe recipe) {
    Snapshot snapshot = new Snapshot();
    snapshot.name = trim(recipe.getName(), 100);
    snapshot.description = trim(recipe.getDescription(), 20000);
    snapshot.coverImage = coverOf(recipe);
    snapshot.cookingTime = recipe.getCookingTime();
    snapshot.difficulty = recipe.getDifficulty();
    snapshot.servings = recipe.getServings();
    snapshot.sharedAt = LocalDateTime.now().format(SHARED_AT);

    List<IngredientLine> ingredients = new ArrayList<>();
    if (recipe.getIngredients() != null) {
      for (RecipeIngredient item : recipe.getIngredients()) {
        if (item == null || item.getIngredient() == null) continue;
        String name = trim(item.getIngredient().getName(), 100);
        if (name.isBlank()) continue;
        ingredients.add(new IngredientLine(name, trim(item.getAmount(), 50)));
        if (ingredients.size() >= 200) break;
      }
    }
    snapshot.ingredients = List.copyOf(ingredients);

    List<CookingStep> source =
        recipe.getSteps() == null ? List.of() : new ArrayList<>(recipe.getSteps());
    source.sort(Comparator.comparing(CookingStep::getStepNumber, Comparator.nullsLast(Integer::compareTo)));
    List<StepLine> steps = new ArrayList<>();
    for (CookingStep step : source) {
      if (step == null) continue;
      String description = trim(step.getDescription(), 10000);
      if (description.isBlank()) continue;
      steps.add(
          new StepLine(
              step.getStepNumber() == null ? steps.size() + 1 : step.getStepNumber(),
              description,
              trim(step.getImage(), 1000)));
      if (steps.size() >= 100) break;
    }
    snapshot.steps = List.copyOf(steps);
    return snapshot;
  }

  private String coverOf(Recipe recipe) {
    String cover = trim(recipe.getCoverImage(), 1000);
    if (!cover.isBlank()) return cover;
    if (recipe.getImages() != null) {
      for (RecipeImage image : recipe.getImages()) {
        if (image != null && image.getUrl() != null && !image.getUrl().isBlank()) {
          return trim(image.getUrl(), 1000);
        }
      }
    }
    return null;
  }

  private String publicCoverUrl(String token, String raw) {
    if (raw == null || raw.isBlank()) return null;
    if (raw.contains("/api/upload/files/")) return "/api/public/recipes/" + token + "/cover";
    if (raw.startsWith("http://") || raw.startsWith("https://")) return raw;
    return null;
  }

  private String publicStepImageUrl(String token, int number, String raw) {
    if (raw == null || raw.isBlank()) return null;
    if (raw.contains("/api/upload/files/")) {
      return "/api/public/recipes/" + token + "/steps/" + number;
    }
    if (raw.startsWith("http://") || raw.startsWith("https://")) return raw;
    return null;
  }

  private String trim(String value, int max) {
    if (value == null) return "";
    String trimmed = value.trim();
    return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
  }

  private String randomToken() {
    byte[] bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }
}
