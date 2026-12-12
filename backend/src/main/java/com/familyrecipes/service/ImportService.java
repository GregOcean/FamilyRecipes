package com.familyrecipes.service;

import com.familyrecipes.entity.*;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.model.ImportRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** 批量导入：逐条落库，单条失败不影响其他；每次导入都写 import_history 供回看。 */
@Service
public class ImportService {
    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final Set<String> TAG_TYPES = Set.of("meal_time", "dish_type", "main_ingredient", "special");
    private final JdbcTemplate db;
    private final RecipeService recipes;
    private final FridgeService fridge;
    private final KitchenService kitchens;
    private final GroupChatMapper groups;
    private final ImportParser parser;

    public ImportService(JdbcTemplate db, RecipeService recipes, FridgeService fridge,
                         KitchenService kitchens, GroupChatMapper groups, ImportParser parser) {
        this.db = db; this.recipes = recipes; this.fridge = fridge;
        this.kitchens = kitchens; this.groups = groups; this.parser = parser;
    }

    public record Item(Long historyId, String name, String status, Long recipeId, String error) { }
    public record Result(String batchId, String format, int total, int imported, int skipped, int failed,
                         List<Item> items) { }

    public Result importBatch(Long userId, Long kitchenId, String filename, byte[] payload) {
        ImportParser.ParseResult parsed = parser.parse(filename, payload);
        Long kitchen = resolveKitchen(userId, kitchenId);
        String batchId = UUID.randomUUID().toString();
        String sourceName = filename == null ? null : truncate(filename, 255);
        int imported = 0, skipped = 0, failed = 0;
        List<Item> items = new ArrayList<>();
        for (ImportRecord record : parsed.records()) {
            String name = record.getName() == null ? "" : record.getName().trim();
            if (name.isEmpty() || name.length() > 100) {
                String error = name.isEmpty() ? "缺少菜名" : "菜名超过100字";
                Long id = history(userId, kitchen, batchId, parsed.format(), sourceName, fingerprint("", name), null, name, "failed", error, record.getRawJson());
                items.add(new Item(id, name, "failed", null, error));
                failed++;
                continue;
            }
            String fp = fingerprint(kitchen, name);
            if (alreadyImported(userId, fp) || existingRecipe(kitchen, name)) {
                String reason = alreadyImported(userId, fp) ? "已导入过" : "厨房里已有同名菜谱";
                Long id = history(userId, kitchen, batchId, parsed.format(), sourceName, fp, null, name, "skipped", reason, record.getRawJson());
                items.add(new Item(id, name, "skipped", null, reason));
                skipped++;
                continue;
            }
            try {
                Recipe recipe = create(userId, kitchen, record);
                Long id = history(userId, kitchen, batchId, parsed.format(), sourceName, fp, recipe.getId(), name, "imported", null, record.getRawJson());
                items.add(new Item(id, name, "imported", recipe.getId(), null));
                imported++;
            } catch (Exception e) {
                String error = truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 500);
                log.warn("导入菜谱失败 user={} name={}: {}", userId, name, error);
                Long id = history(userId, kitchen, batchId, parsed.format(), sourceName, fp, null, name, "failed", error, record.getRawJson());
                items.add(new Item(id, name, "failed", null, error));
                failed++;
            }
        }
        return new Result(batchId, parsed.format(), parsed.records().size(), imported, skipped, failed, items);
    }

    private Recipe create(Long userId, Long kitchen, ImportRecord in) {
        Recipe r = new Recipe();
        r.setName(truncate(in.getName().trim(), 100));
        r.setDescription(truncate(in.getNotes() == null ? "" : in.getNotes(), 500));
        r.setCreatorId(userId);
        r.setKitchenId(kitchen);
        r.setVisibility("group");
        if (in.getServings() != null && in.getServings() > 0 && in.getServings() <= 50) r.setServings(in.getServings());

        List<RecipeTag> tags = new ArrayList<>();
        if (in.getTags() != null) {
            for (var entry : in.getTags().entrySet()) {
                for (String value : entry.getValue()) {
                    if (value == null || value.isBlank()) continue;
                    var tag = new RecipeTag();
                    tag.setTagType(TAG_TYPES.contains(entry.getKey()) ? entry.getKey() : "special");
                    tag.setTagValue(truncate(value.trim(), 50));
                    tags.add(tag);
                }
            }
        }
        List<RecipeIngredient> ingredients = new ArrayList<>();
        if (in.getIngredients() != null) {
            for (String raw : in.getIngredients()) {
                if (raw == null || raw.isBlank()) continue;
                String name = truncate(raw.trim(), 60);
                try {
                    Ingredient ingredient = fridge.getOrCreateIngredient(name, null);
                    var ri = new RecipeIngredient();
                    ri.setIngredientId(ingredient.getId());
                    ri.setIngredient(ingredient);
                    ingredients.add(ri);
                } catch (Exception e) {
                    log.debug("导入食材失败 {}: {}", name, e.getMessage());
                }
            }
        }
        List<CookingStep> steps = new ArrayList<>();
        if (in.getSteps() != null) {
            int i = 1;
            for (String text : in.getSteps()) {
                if (text == null || text.isBlank()) continue;
                var step = new CookingStep();
                step.setStepNumber(i++);
                step.setDescription(truncate(text.trim(), 10000));
                steps.add(step);
            }
        }
        return recipes.createRecipe(r, tags, ingredients, steps, List.of(), List.of());
    }

    public List<Map<String, Object>> history(Long userId, String status, int limit) {
        int cap = Math.max(1, Math.min(limit, 300));
        String sql = """
            SELECT h.id, h.batch_id, h.format, h.source_name, h.recipe_id, h.name, h.status, h.error,
                   h.created_at, h.updated_at, r.cover_image, r.description
            FROM import_history h LEFT JOIN recipe r ON r.id=h.recipe_id
            WHERE h.user_id=? AND (? IS NULL OR h.status=?)
            ORDER BY h.id DESC LIMIT ?""";
        return db.queryForList(sql, userId, status, status, cap);
    }

    public int markReviewed(Long userId, Long id) {
        int updated = db.update("UPDATE import_history SET status='reviewed' WHERE id=? AND user_id=? AND status<>'failed'", id, userId);
        return updated;
    }

    private boolean alreadyImported(Long userId, String fp) {
        Integer n = db.queryForObject(
            "SELECT COUNT(*) FROM import_history WHERE user_id=? AND fingerprint=? AND status IN ('imported','reviewed')",
            Integer.class, userId, fp);
        return n != null && n > 0;
    }

    private boolean existingRecipe(Long kitchen, String name) {
        Integer n = db.queryForObject("SELECT COUNT(*) FROM recipe WHERE kitchen_id=? AND name=? AND deleted_at IS NULL",
            Integer.class, kitchen, name.trim());
        return n != null && n > 0;
    }

    private Long history(Long userId, Long kitchen, String batchId, String format, String sourceName,
                         String fp, Long recipeId, String name, String status, String error, String raw) {
        db.update("""
            INSERT INTO import_history(user_id,kitchen_id,batch_id,format,source_name,fingerprint,recipe_id,name,status,error,raw_json)
            VALUES(?,?,?,?,?,?,?,?,?,?,CAST(? AS JSON))""",
            userId, kitchen, batchId, format, sourceName, fp, recipeId, truncate(name, 100), status, error,
            raw == null || raw.isBlank() ? null : raw);
        return db.queryForObject("SELECT id FROM import_history WHERE batch_id=? ORDER BY id DESC LIMIT 1", Long.class, batchId);
    }

    private Long resolveKitchen(Long userId, Long kitchenId) {
        if (kitchenId != null) return kitchens.requireMember(kitchenId, userId).getId();
        List<Kitchen> list = kitchens.list(userId);
        Long personalGroup = groups.findPersonalGroupId(userId);
        if (personalGroup != null) {
            for (Kitchen k : list) if (personalGroup.equals(k.getGroupId())) return k.getId();
        }
        if (!list.isEmpty()) return list.get(0).getId();
        throw new com.familyrecipes.common.ApiException(400, "请先在厨房页创建一间厨房");
    }

    private static String fingerprint(Long kitchen, String name) {
        return sha256("import|" + kitchen + "|" + normalize(name));
    }

    private static String fingerprint(String name, String ignored) {
        return sha256("import|" + normalize(name));
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String sha256(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            var sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
