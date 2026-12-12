package com.familyrecipes.service;

import com.familyrecipes.entity.*;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.model.ImportRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.*;

/** 批量导入：逐条落库，单条失败不影响其他；每次导入都写 import_history 供回看。 */
@Service
public class ImportService {
    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final Set<String> TAG_TYPES = Set.of(
        "meal_time", "dish_type", "main_ingredient", "special", "taste", "cuisine", "custom");
    private final JdbcTemplate db;
    private final RecipeService recipes;
    private final FridgeService fridge;
    private final KitchenService kitchens;
    private final GroupChatMapper groups;
    private final ImportParser parser;
    private final ObjectMapper json = new ObjectMapper();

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
            boolean wasImported = alreadyImported(userId, fp);
            if (wasImported || existingRecipe(kitchen, name)) {
                String reason = wasImported ? "已导入过" : "厨房里已有同名菜谱";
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
        r.setDescription(truncate(in.getNotes() == null ? "" : in.getNotes(), 5000));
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
            LocalDate today = LocalDate.now();
            for (String raw : in.getIngredients()) {
                if (raw == null || raw.isBlank()) continue;
                IngredientTextParser.Parsed parsed = IngredientTextParser.parse(raw, today);
                String name = truncate(parsed.name() == null || parsed.name().isBlank() ? raw.trim() : parsed.name().trim(), 50);
                if (name.isEmpty()) continue;
                try {
                    Ingredient ingredient = fridge.getOrCreateIngredient(name, null);
                    var ri = new RecipeIngredient();
                    ri.setIngredientId(ingredient.getId());
                    ri.setIngredient(ingredient);
                    if (parsed.amount() != null && !parsed.amount().isBlank()) {
                        ri.setAmount(truncate(parsed.amount().trim(), 50));
                    }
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
        List<ExternalRecipe> externalRecipes = new ArrayList<>();
        String cleanUrl = validHttpUrl(in.getUrl(), 500);
        if (cleanUrl != null) {
            var ext = new ExternalRecipe();
            String title = (in.getSource() != null && !in.getSource().isBlank()) ? in.getSource().trim() : r.getName();
            ext.setTitle(truncate(title, 200));
            ext.setUrl(cleanUrl);
            externalRecipes.add(ext);
        }
        List<RestaurantLink> restaurantLinks = buildRestaurantLinks(in, r.getName());
        return recipes.createRecipe(r, tags, ingredients, steps, List.of(), externalRecipes, restaurantLinks);
    }

    private List<RestaurantLink> buildRestaurantLinks(ImportRecord in, String fallbackTitle) {
        List<RestaurantLink> links = new ArrayList<>();
        String singleUrl = validHttpUrl(in.getRestaurantUrl(), 1000);
        if (singleUrl != null) {
            var rl = new RestaurantLink();
            String title = (in.getRestaurantName() != null && !in.getRestaurantName().isBlank())
                ? in.getRestaurantName().trim() : fallbackTitle;
            rl.setTitle(truncate(title, 200));
            rl.setUrl(singleUrl);
            links.add(rl);
        }
        if (in.getRestaurantLinks() != null) {
            for (ImportRecord.RestaurantItem item : in.getRestaurantLinks()) {
                if (links.size() >= 30) break;
                String u = validHttpUrl(item.url(), 1000);
                if (u == null) continue;
                var rl = new RestaurantLink();
                String title = (item.title() != null && !item.title().isBlank()) ? item.title().trim() : fallbackTitle;
                rl.setTitle(truncate(title, 200));
                rl.setUrl(u);
                if (item.notes() != null && !item.notes().isBlank()) rl.setNotes(truncate(item.notes().trim(), 2000));
                links.add(rl);
            }
        }
        return links;
    }

    private static String validHttpUrl(String raw, int maxLen) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (trimmed.length() > maxLen) return null;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!List.of("http", "https").contains(scheme) || uri.getHost() == null || uri.getUserInfo() != null) {
                return null;
            }
            return uri.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public List<Map<String, Object>> history(Long userId, String status, int limit) {
        int cap = Math.max(1, Math.min(limit, 300));
        String sql = """
            SELECT h.id, h.batch_id, h.format, h.source_name,
                   CASE WHEN r.deleted_at IS NULL THEN r.id ELSE NULL END AS recipe_id,
                   h.name, h.status, h.error, h.created_at, h.updated_at,
                   CASE WHEN r.deleted_at IS NULL THEN r.cover_image ELSE NULL END AS cover_image,
                   CASE WHEN r.deleted_at IS NULL THEN r.description ELSE NULL END AS description
            FROM import_history h LEFT JOIN recipe r ON r.id=h.recipe_id
            WHERE h.user_id=? AND (? IS NULL OR h.status=?)
            ORDER BY h.id DESC LIMIT ?""";
        return db.queryForList(sql, userId, status, status, cap);
    }

    public int markReviewed(Long userId, Long id) {
        return db.update("UPDATE import_history SET status='reviewed' WHERE id=? AND user_id=? AND status<>'failed'", id, userId);
    }

    private boolean alreadyImported(Long userId, String fp) {
        Integer n = db.queryForObject("""
            SELECT COUNT(*) FROM import_history h
            JOIN recipe r ON r.id = h.recipe_id
            WHERE h.user_id=? AND h.fingerprint=? AND h.status IN ('imported','reviewed') AND r.deleted_at IS NULL""",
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
        String safeRaw = ensureValidJson(raw);
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        db.update(conn -> {
            var ps = conn.prepareStatement("""
                INSERT INTO import_history(user_id,kitchen_id,batch_id,format,source_name,fingerprint,recipe_id,name,status,error,raw_json)
                VALUES(?,?,?,?,?,?,?,?,?,?,CAST(? AS JSON))""", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setObject(2, kitchen);
            ps.setString(3, batchId);
            ps.setString(4, format);
            ps.setString(5, sourceName);
            ps.setString(6, fp);
            ps.setObject(7, recipeId);
            ps.setString(8, truncate(name == null ? "" : name, 100));
            ps.setString(9, status);
            ps.setString(10, error);
            ps.setString(11, safeRaw);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        return key == null ? null : key.longValue();
    }

    private String ensureValidJson(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            json.readTree(raw);
            return raw;
        } catch (Exception ignored) {
            try {
                return json.writeValueAsString(Map.of("raw", raw));
            } catch (Exception e) {
                return null;
            }
        }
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
