package com.familyrecipes.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 一次性目录清理：无图公开菜谱、食材名称中英混排。所有删除均为软删除。 */
@Service
public class CatalogCleanupService {
  private static final Pattern CJK = Pattern.compile("[\\u3400-\\u9FFF]+");
  private static final Map<String, String> ENGLISH =
      Map.ofEntries(
          Map.entry("milk", "牛奶"),
          Map.entry("egg", "鸡蛋"),
          Map.entry("eggs", "鸡蛋"),
          Map.entry("vegetable", "青菜"),
          Map.entry("vegetables", "青菜"),
          Map.entry("chicken", "鸡肉"),
          Map.entry("beef", "牛肉"),
          Map.entry("pork", "猪肉"),
          Map.entry("fish", "鱼"),
          Map.entry("shrimp", "虾"),
          Map.entry("tofu", "豆腐"),
          Map.entry("salt", "盐"),
          Map.entry("sugar", "糖"),
          Map.entry("soy sauce", "酱油"),
          Map.entry("ginger", "姜"),
          Map.entry("garlic", "蒜"),
          Map.entry("onion", "洋葱"),
          Map.entry("tomato", "番茄"),
          Map.entry("potato", "土豆"),
          Map.entry("carrot", "胡萝卜"),
          Map.entry("rice", "米饭"),
          Map.entry("flour", "面粉"),
          Map.entry("water", "水"),
          Map.entry("oil", "食用油"),
          Map.entry("pepper", "胡椒"),
          Map.entry("t okinawa brw sgr", "冲绳黑糖"));

  @Autowired JdbcTemplate db;

  public Map<String, Object> preview() {
    List<Map<String, Object>> missing =
        db.queryForList(
            "SELECT r.id,r.name FROM recipe r WHERE r.visibility='public' AND r.deleted_at IS NULL "
                + "AND COALESCE(r.cover_image,'')='' "
                + "AND NOT EXISTS(SELECT 1 FROM recipe_image i WHERE i.recipe_id=r.id AND COALESCE(i.url,'')<>'') "
                + "AND NOT EXISTS(SELECT 1 FROM cooking_step s WHERE s.recipe_id=r.id AND COALESCE(s.image,'')<>'') "
                + "AND NOT EXISTS(SELECT 1 FROM external_recipe e WHERE e.recipe_id=r.id AND COALESCE(e.thumbnail,'')<>'') "
                + "ORDER BY r.id");
    List<Map<String, Object>> mixed =
        db.queryForList(
            "SELECT id,name FROM ingredient WHERE name REGEXP '[A-Za-z]' ORDER BY id");
    List<Map<String, Object>> english = new ArrayList<>();
    List<Map<String, Object>> bilingual = new ArrayList<>();
    for (Map<String, Object> row : mixed) {
      String name = String.valueOf(row.get("name"));
      if (canonical(name) == null) english.add(row);
      else if (!canonical(name).equals(name)) bilingual.add(row);
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("publicRecipesWithoutImage", missing.size());
    out.put("publicRecipesWithoutImageIds", missing.stream().map(row -> row.get("id")).toList());
    out.put("publicRecipesWithoutImageSample", missing.stream().limit(20).toList());
    out.put("bilingualIngredients", bilingual);
    out.put("englishOnlyIngredients", english);
    out.put(
        "mixedLanguagePublicRecipes",
        db.queryForList(
            "SELECT id,name FROM recipe WHERE visibility='public' AND deleted_at IS NULL "
                + "AND (name REGEXP '[A-Za-z]' OR description REGEXP '[A-Za-z]') ORDER BY id LIMIT 50"));
    out.put("imageRule", "封面 / recipe_image / 步骤图 / 外链缩略图任一存在即保留");
    return out;
  }

  @Transactional
  public Map<String, Object> apply() {
    List<Long> missingIds =
        db.queryForList(
            "SELECT r.id FROM recipe r WHERE r.visibility='public' AND r.deleted_at IS NULL "
                + "AND COALESCE(r.cover_image,'')='' "
                + "AND NOT EXISTS(SELECT 1 FROM recipe_image i WHERE i.recipe_id=r.id AND COALESCE(i.url,'')<>'') "
                + "AND NOT EXISTS(SELECT 1 FROM cooking_step s WHERE s.recipe_id=r.id AND COALESCE(s.image,'')<>'') "
                + "AND NOT EXISTS(SELECT 1 FROM external_recipe e WHERE e.recipe_id=r.id AND COALESCE(e.thumbnail,'')<>'') "
                + "ORDER BY r.id",
            Long.class);
    int deleted = 0;
    for (Long id : missingIds) {
      deleted +=
          db.update(
              "UPDATE recipe SET deleted_at=NOW(),updated_at=NOW() WHERE id=? AND deleted_at IS NULL",
              id);
    }

    List<Map<String, Object>> ingredients =
        db.queryForList("SELECT id,name FROM ingredient WHERE name REGEXP '[A-Za-z]' ORDER BY id");
    List<String> renamed = new ArrayList<>();
    List<String> merged = new ArrayList<>();
    List<String> unresolved = new ArrayList<>();
    for (Map<String, Object> row : ingredients) {
      long id = ((Number) row.get("id")).longValue();
      String oldName = String.valueOf(row.get("name"));
      String canonical = canonical(oldName);
      if (canonical == null || canonical.equals(oldName)) {
        if (canonical == null && !oldName.isBlank()) unresolved.add(oldName);
        continue;
      }
      List<Long> targets = db.queryForList("SELECT id FROM ingredient WHERE name=? AND id<>?", Long.class, canonical, id);
      if (targets.isEmpty()) {
        db.update(
            "UPDATE ingredient SET name=?,aliases=JSON_ARRAY_APPEND(COALESCE(aliases,JSON_ARRAY()),'$',?) WHERE id=?",
            canonical,
            oldName,
            id);
        renamed.add(oldName + " → " + canonical);
      } else {
        long target = targets.get(0);
        moveReferences(id, target);
        db.update(
            "UPDATE ingredient SET aliases=JSON_ARRAY_APPEND(COALESCE(aliases,JSON_ARRAY()),'$',?) WHERE id=?",
            oldName,
            target);
        db.update("DELETE FROM ingredient WHERE id=?", id);
        merged.add(oldName + " → " + canonical + " (#" + target + ")");
      }
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("deletedPublicRecipes", deleted);
    out.put("deletedPublicRecipeIds", missingIds);
    out.put("renamedIngredients", renamed);
    out.put("mergedIngredients", merged);
    out.put("unresolvedEnglishIngredients", unresolved);
    out.put("note", "删除为软删除（deleted_at），可在数据库中恢复；食材引用已合并。");
    return out;
  }

  private void moveReferences(long oldId, long targetId) {
    db.update("UPDATE recipe_ingredient SET ingredient_id=? WHERE ingredient_id=?", targetId, oldId);
    db.update("UPDATE fridge_item SET ingredient_id=? WHERE ingredient_id=?", targetId, oldId);
    db.update("UPDATE user_preference SET ingredient_id=? WHERE ingredient_id=?", targetId, oldId);
    db.update("UPDATE IGNORE ingredient_user_alias SET ingredient_id=? WHERE ingredient_id=?", targetId, oldId);
    db.update("DELETE FROM ingredient_user_alias WHERE ingredient_id=?", oldId);
    db.update("UPDATE ingredient SET base_ingredient_id=? WHERE base_ingredient_id=?", targetId, oldId);
  }

  /** 返回中文规范名；纯英文可命中词典时返回中文，否则 null。 */
  private String canonical(String name) {
    if (name == null) return null;
    String text = name.trim();
    Matcher cjk = CJK.matcher(text);
    StringBuilder chinese = new StringBuilder();
    while (cjk.find()) chinese.append(cjk.group());
    if (!chinese.isEmpty()) {
      return chinese.toString();
    }
    String normalized = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    return ENGLISH.get(normalized);
  }
}
