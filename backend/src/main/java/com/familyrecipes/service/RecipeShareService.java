package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.CookingStep;
import com.familyrecipes.entity.ExternalRecipe;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.entity.RecipeImage;
import com.familyrecipes.entity.RecipeIngredient;
import com.familyrecipes.entity.RecipeTag;
import com.familyrecipes.entity.RestaurantLink;
import com.familyrecipes.util.ExternalLinkParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 菜谱主动外部分享（/r/{token}）。
 *
 * <p>与「公开菜谱广场（visibility=public）」不同：主动分享是创建者或拥有查看权限的家人/好友明确发起的分享行为，
 * 快照中会完整保留分享者可见的全部内容（包括简介心得、多维标签、食材用量、步骤与计时、全部实拍图、做法教程链接，
 * 以及店铺/饭店/外卖链接）。链接默认 30 天过期，删除菜谱或主动撤销时立即失效。
 */
@Service
public class RecipeShareService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final DateTimeFormatter SHARED_AT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
  private static final int SHARE_DAYS = 30;
  private static final int CURRENT_SCHEMA_VERSION = 2;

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
    public Integer duration;

    public StepLine() {}

    public StepLine(Integer number, String description) {
      this(number, description, null, null);
    }

    public StepLine(Integer number, String description, String image) {
      this(number, description, image, null);
    }

    public StepLine(Integer number, String description, String image, Integer duration) {
      this.number = number;
      this.description = description;
      this.image = image;
      this.duration = duration;
    }
  }

  public static class GalleryImage {
    public String image;
    public String caption;

    public GalleryImage() {}

    public GalleryImage(String image, String caption) {
      this.image = image;
      this.caption = caption;
    }
  }

  public static class LinkLine {
    public String title;
    public String url;
    public String source;
    public String notes;

    public LinkLine() {}

    public LinkLine(String title, String url, String source, String notes) {
      this.title = title;
      this.url = url;
      this.source = source;
      this.notes = notes;
    }
  }

  /** 存在 recipe_share.payload 里的完整分享快照。 */
  public static class Snapshot {
    public Integer schemaVersion;
    public String name;
    public String sourceRecipeName;
    public String description;
    public String coverImage;
    public String sharedAt;
    public Integer cookingTime;
    public Integer difficulty;
    public Integer servings;
    public List<String> tags = List.of();
    public List<IngredientLine> ingredients = List.of();
    public List<StepLine> steps = List.of();
    public List<GalleryImage> images = List.of();
    public List<LinkLine> externalLinks = List.of();
    public List<LinkLine> restaurantLinks = List.of();
  }

  /** 公开分享页/API 看到的完整字段；本地上传图片会映射为绑定 token 的免登录受限地址。 */
  public static class PublicView {
    public String name;
    public String sourceRecipeName;
    public String description;
    public String coverUrl;
    public String sharedAt;
    public Integer cookingTime;
    public Integer difficulty;
    public Integer servings;
    public List<String> tags = List.of();
    public List<IngredientLine> ingredients = List.of();
    public List<StepLine> steps = List.of();
    public List<GalleryImage> images = List.of();
    public List<LinkLine> externalLinks = List.of();
    public List<LinkLine> restaurantLinks = List.of();
  }

  @Transactional
  public Share share(Long recipeId, Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
    access.requireRead(recipeId, userId);

    Recipe recipe = recipes.getRecipeDetail(recipeId, userId);
    if (recipe == null) throw new ApiException(404, "菜谱不存在");
    String payload;
    try {
      payload = json.writeValueAsString(snapshot(recipe));
    } catch (Exception e) {
      throw new ApiException(500, "分享内容生成失败", e);
    }

    List<String> existing =
        db.query(
            "SELECT token FROM recipe_share WHERE recipe_id=? AND created_by=?"
                + " AND revoked_at IS NULL AND expires_at>NOW() ORDER BY id DESC LIMIT 1",
            (rs, n) -> rs.getString(1),
            recipeId,
            userId);
    if (!existing.isEmpty()) {
      String token = existing.get(0);
      db.update(
          "UPDATE recipe_share SET payload=?, expires_at=TIMESTAMPADD(DAY,?,NOW()) WHERE token=?",
          payload,
          SHARE_DAYS,
          token);
      return new Share(token);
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
    view.sourceRecipeName = snapshot.sourceRecipeName;
    view.description = snapshot.description;
    view.sharedAt = snapshot.sharedAt;
    view.cookingTime = snapshot.cookingTime;
    view.difficulty = snapshot.difficulty;
    view.servings = snapshot.servings;
    view.tags = snapshot.tags == null ? List.of() : snapshot.tags;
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
                publicStepImageUrl(token, number, step.image),
                step.duration));
      }
    }
    view.steps = List.copyOf(publicSteps);

    List<GalleryImage> publicImages = new ArrayList<>();
    if (snapshot.images != null) {
      for (int index = 0; index < snapshot.images.size(); index++) {
        GalleryImage img = snapshot.images.get(index);
        if (img == null) continue;
        String url = publicGalleryImageUrl(token, index, img.image);
        if (url != null) {
          publicImages.add(new GalleryImage(url, img.caption));
        }
      }
    }
    view.images = List.copyOf(publicImages);
    view.externalLinks = snapshot.externalLinks == null ? List.of() : snapshot.externalLinks;
    view.restaurantLinks = snapshot.restaurantLinks == null ? List.of() : snapshot.restaurantLinks;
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

  /** 额外实拍图集中的单张本地图片。 */
  public Path galleryImage(String token, int index) {
    Snapshot snapshot = load(token);
    if (snapshot.images != null && index >= 0 && index < snapshot.images.size()) {
      GalleryImage img = snapshot.images.get(index);
      if (img != null && img.image != null && !img.image.isBlank()) {
        return media.readPublicUrl(img.image);
      }
    }
    throw new ApiException(404, "菜谱图片不存在或不可访问");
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

  private record StoredShare(Long recipeId, Long createdBy, Snapshot snapshot) {}

  private Snapshot load(String token) {
    if (token == null || !token.matches("[0-9a-f]{32}")) {
      throw new ApiException(404, "分享链接不存在或已失效");
    }
    List<StoredShare> rows =
        db.query(
            "SELECT recipe_id, created_by, payload FROM recipe_share"
                + " WHERE token=? AND revoked_at IS NULL AND expires_at>NOW()",
            (rs, n) -> {
              try {
                return new StoredShare(
                    rs.getLong(1),
                    rs.getLong(2),
                    json.readValue(rs.getString(3), Snapshot.class));
              } catch (Exception e) {
                throw new ApiException(500, "分享内容读取失败", e);
              }
            },
            token);
    if (rows.isEmpty()) throw new ApiException(404, "分享链接不存在或已失效");
    StoredShare stored = rows.get(0);
    Snapshot snap = stored.snapshot();
    // 兼容升级前已生成的旧版有效分享链接：首次访问时自动补齐店铺链接、做法链接、标签与更多图片
    if (snap.schemaVersion == null || snap.schemaVersion < CURRENT_SCHEMA_VERSION) {
      try {
        Recipe live = recipes.getRecipeDetail(stored.recipeId(), stored.createdBy());
        if (live != null) {
          Snapshot upgraded = snapshot(live);
          if (snap.sharedAt != null && !snap.sharedAt.isBlank()) {
            upgraded.sharedAt = snap.sharedAt;
          }
          db.update(
              "UPDATE recipe_share SET payload=? WHERE token=?",
              json.writeValueAsString(upgraded),
              token);
          return upgraded;
        }
      } catch (Exception ignored) {
        // 原菜谱若对创建分享者已不可读，继续安全返回旧快照
      }
    }
    return snap;
  }

  Snapshot snapshot(Recipe recipe) {
    Snapshot snapshot = new Snapshot();
    snapshot.schemaVersion = CURRENT_SCHEMA_VERSION;
    snapshot.name = trim(recipe.getName(), 100);
    snapshot.sourceRecipeName = trim(recipe.getSourceRecipeName(), 100);
    snapshot.description = trim(recipe.getDescription(), 20000);
    snapshot.coverImage = coverOf(recipe);
    snapshot.cookingTime = recipe.getCookingTime();
    snapshot.difficulty = recipe.getDifficulty();
    snapshot.servings = recipe.getServings();
    snapshot.sharedAt = LocalDateTime.now().format(SHARED_AT);

    if (recipe.getTags() != null) {
      Set<String> tagValues = new LinkedHashSet<>();
      for (RecipeTag tag : recipe.getTags()) {
        if (tag == null) continue;
        String val = trim(tag.getTagValue(), 40);
        if (!val.isBlank()) tagValues.add(val);
        if (tagValues.size() >= 30) break;
      }
      snapshot.tags = List.copyOf(tagValues);
    }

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
    Set<String> usedImageUrls = new LinkedHashSet<>();
    if (snapshot.coverImage != null && !snapshot.coverImage.isBlank()) {
      usedImageUrls.add(snapshot.coverImage);
    }
    for (CookingStep step : source) {
      if (step == null) continue;
      String description = trim(step.getDescription(), 10000);
      String stepImg = trim(step.getImage(), 1000);
      if (description.isBlank() && stepImg.isBlank()) continue;
      if (!stepImg.isBlank()) usedImageUrls.add(stepImg);
      Integer dur = step.getDuration() != null && step.getDuration() > 0 ? step.getDuration() : null;
      steps.add(
          new StepLine(
              step.getStepNumber() == null ? steps.size() + 1 : step.getStepNumber(),
              description,
              stepImg.isBlank() ? null : stepImg,
              dur));
      if (steps.size() >= 100) break;
    }
    snapshot.steps = List.copyOf(steps);

    List<GalleryImage> extraImages = new ArrayList<>();
    if (recipe.getImages() != null) {
      for (RecipeImage img : recipe.getImages()) {
        if (img == null) continue;
        String url = trim(img.getUrl(), 1000);
        if (url.isBlank() || !usedImageUrls.add(url)) continue;
        extraImages.add(new GalleryImage(url, trim(img.getCaption(), 300)));
        if (extraImages.size() >= 30) break;
      }
    }
    snapshot.images = List.copyOf(extraImages);

    List<LinkLine> extLinks = new ArrayList<>();
    if (recipe.getExternalRecipes() != null) {
      for (ExternalRecipe ext : recipe.getExternalRecipes()) {
        if (ext == null) continue;
        String safeUrl = safeHttpUrl(ext.getUrl());
        if (safeUrl == null) continue;
        String title = trim(ext.getTitle(), 200);
        String src = trim(ext.getSource(), 40);
        if (src.isBlank()) src = ExternalLinkParser.sourceForUrl(safeUrl);
        extLinks.add(
            new LinkLine(
                title.isBlank() ? safeUrl : title,
                safeUrl,
                src,
                trim(ext.getNotes(), 2000)));
        if (extLinks.size() >= 30) break;
      }
    }
    snapshot.externalLinks = List.copyOf(extLinks);

    List<LinkLine> shopLinks = new ArrayList<>();
    if (recipe.getRestaurantLinks() != null) {
      for (RestaurantLink rl : recipe.getRestaurantLinks()) {
        if (rl == null) continue;
        String safeUrl = safeHttpUrl(rl.getUrl());
        if (safeUrl == null) continue;
        String title = trim(rl.getTitle(), 200);
        String src = trim(rl.getSource(), 40);
        if (src.isBlank()) src = ExternalLinkParser.sourceForUrl(safeUrl);
        shopLinks.add(
            new LinkLine(
                title.isBlank() ? safeUrl : title,
                safeUrl,
                src,
                trim(rl.getNotes(), 2000)));
        if (shopLinks.size() >= 30) break;
      }
    }
    snapshot.restaurantLinks = List.copyOf(shopLinks);

    return snapshot;
  }

  private String safeHttpUrl(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String candidate = trim(raw, 1000);
    try {
      java.net.URI uri = java.net.URI.create(candidate);
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
      if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
      if (uri.getHost() == null || uri.getHost().isBlank()) return null;
      return uri.toString();
    } catch (Exception e) {
      return null;
    }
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

  private String publicGalleryImageUrl(String token, int index, String raw) {
    if (raw == null || raw.isBlank()) return null;
    if (raw.contains("/api/upload/files/")) {
      return "/api/public/recipes/" + token + "/images/" + index;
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
