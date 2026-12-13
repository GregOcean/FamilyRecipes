package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.model.ImportRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 批量导入解析：仅支持标准 JSON（.json）文件，确保食材用量、分步做法与计时、多维标签、
 * 做法外链、非公开饭店/外卖外链等嵌套结构无损表达。
 * 只有菜名 name 是硬要求；其余字段缺失或类型不符时按“缺失”处理，不整批失败。
 */
@Component
public class ImportParser {
    public static final int MAX_ROWS = 500;
    private final ObjectMapper json = new ObjectMapper();

    public record ParseResult(String format, List<ImportRecord> records) { }

    public ParseResult parse(String filename, byte[] payload) {
        String text = new String(payload, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String trimmed = text.trim();
        if (trimmed.isEmpty()) throw new ApiException(400, "JSON 文件是空的");
        // 兼容用户直接把 AI 带 ```json ... ``` 代码块保存成文件的情况
        if (trimmed.startsWith("```")) {
            trimmed = trimmed.replaceFirst("^```(?:json|JSON)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            throw new ApiException(400, "仅支持 JSON（.json）格式导入，请复制页面上的 AI 提示词将表格或笔记转为 JSON 文件后再导入");
        }
        return new ParseResult("json", parseJson(trimmed));
    }

    private List<ImportRecord> parseJson(String text) {
        JsonNode root;
        try {
            root = json.readTree(text);
        } catch (Exception e) {
            throw new ApiException(400, "JSON 语法不正确，请检查是否缺少括号、逗号或引号");
        }
        JsonNode list = root;
        if (root.isObject() && !root.has("name") && !root.has("菜名") && !root.has("名称") && !root.has("title")) {
            for (String key : List.of("recipes", "items", "data")) {
                if (root.path(key).isArray()) { list = root.path(key); break; }
            }
            if (list.isObject() && list == root) list = json.createArrayNode().add(root);
        }
        if (list.isObject()) list = json.createArrayNode().add(list);
        if (!list.isArray()) throw new ApiException(400, "JSON 顶层需要是 {\"recipes\": [...]} 或数组 [...] 结构");
        if (list.size() > MAX_ROWS) throw new ApiException(400, "一次最多导入 " + MAX_ROWS + " 道菜谱");
        List<ImportRecord> records = new ArrayList<>();
        for (JsonNode node : list) records.add(parseJsonRecord(node));
        return records;
    }

    private ImportRecord parseJsonRecord(JsonNode node) {
        ImportRecord r = new ImportRecord();
        if (node != null && node.isTextual()) {
            String name = node.asText("").trim();
            r.setName(name.isEmpty() ? null : name);
            r.setRawJson(node.toString());
            return r;
        }
        if (node == null || !node.isObject()) {
            r.setRawJson(node == null ? "null" : node.toString());
            return r;
        }
        r.setName(text(node, "name", "菜名", "名称", "标题", "title"));
        r.setNotes(text(node, "notes", "description", "备注", "描述", "简介", "心得"));
        r.setCookingTime(parseMinutes(node, "cooking_time", "cookingTime", "minutes", "耗时", "烹饪时间", "时长"));
        r.setDifficulty(parseDifficulty(node, "difficulty", "难度"));
        r.setServings(integer(node, "servings", "份数", "人份"));
        r.setVisibility(parseVisibility(text(node, "visibility", "可见性")));
        r.setIngredients(parseIngredients(node, "ingredients", "食材", "用料", "材料", "配料"));
        r.setSteps(parseSteps(node, "steps", "做法", "步骤", "instructions", "directions"));
        r.setUrl(text(node, "url", "链接", "网址", "source_url", "做法链接"));
        r.setSource(text(node, "source", "来源"));
        r.setExternalRecipes(parseLinks(node, "external_recipes", "externalRecipes", "tutorial_links", "links", "做法链接列表"));
        r.setRestaurantUrl(text(node, "restaurant_url", "restaurantUrl", "饭店链接", "外卖链接", "餐厅链接"));
        r.setRestaurantName(text(node, "restaurant_name", "restaurantName", "restaurant", "饭店", "餐厅", "店名"));
        r.setRestaurantLinks(parseLinks(node, "restaurant_links", "restaurantLinks", "restaurants", "饭店链接列表"));
        r.setImages(listField(node, "images", "图片"));
        r.setTags(tags(node));
        r.setRawJson(node.toString());
        return r;
    }

    private List<ImportRecord.IngredientItem> parseIngredients(JsonNode record, String... keys) {
        JsonNode node = firstNode(record, keys);
        if (node == null) return null;
        List<ImportRecord.IngredientItem> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    String name = text(item, "name", "名称", "食材", "ingredient");
                    String amount = text(item, "amount", "用量", "quantity", "份量");
                    Boolean isMain = bool(item, "is_main", "isMain", "主料", "主要食材");
                    if (name != null) list.add(new ImportRecord.IngredientItem(name, amount, isMain));
                } else if (item.isTextual()) {
                    ImportRecord.IngredientItem parsed = parseIngredientText(item.asText());
                    if (parsed != null) list.add(parsed);
                }
            }
        } else if (node.isTextual()) {
            for (String v : splitList(node.asText())) {
                ImportRecord.IngredientItem parsed = parseIngredientText(v);
                if (parsed != null) list.add(parsed);
            }
        }
        return list.isEmpty() ? null : list;
    }

    static ImportRecord.IngredientItem parseIngredientText(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        if (trimmed.contains("|")) {
            String[] parts = trimmed.split("\\|", 2);
            String name = parts[0].trim();
            String amount = parts[1].trim();
            return name.isEmpty() ? null : new ImportRecord.IngredientItem(name, amount.isEmpty() ? null : amount, null);
        }
        if (trimmed.contains("：") || trimmed.contains(":")) {
            String[] parts = trimmed.split("[：:]", 2);
            String name = parts[0].trim();
            String amount = parts[1].trim();
            if (!name.isEmpty()) {
                return new ImportRecord.IngredientItem(name, amount.isEmpty() ? null : amount, null);
            }
        }
        IngredientTextParser.Parsed parsed = IngredientTextParser.parse(trimmed, LocalDate.now());
        String name = (parsed.name() == null || parsed.name().isBlank()) ? trimmed : parsed.name().trim();
        String amount = (parsed.amount() == null || parsed.amount().isBlank()) ? null : parsed.amount().trim();
        return name.isEmpty() ? null : new ImportRecord.IngredientItem(name, amount, null);
    }

    private List<ImportRecord.StepItem> parseSteps(JsonNode record, String... keys) {
        JsonNode node = firstNode(record, keys);
        if (node == null) return null;
        List<ImportRecord.StepItem> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    String desc = text(item, "description", "text", "step", "content", "做法", "步骤", "描述", "name", "名称");
                    Integer duration = parseMinutes(item, "duration", "minutes", "timer", "计时", "分钟", "时长");
                    if (desc != null) list.add(new ImportRecord.StepItem(stripStepPrefix(desc), duration));
                } else if (item.isTextual()) {
                    String desc = stripStepPrefix(item.asText());
                    if (!desc.isEmpty()) list.add(new ImportRecord.StepItem(desc, null));
                }
            }
        } else if (node.isTextual()) {
            for (String v : node.asText().split("[;；\\n]+")) {
                String desc = stripStepPrefix(v);
                if (!desc.isEmpty()) list.add(new ImportRecord.StepItem(desc, null));
            }
        }
        return list.isEmpty() ? null : list;
    }

    private static String stripStepPrefix(String raw) {
        if (raw == null) return "";
        return raw.trim().replaceFirst("^(?:第\\s*\\d+\\s*步[：:.、\\s]*|\\d+[.、)）]\\s*)", "").trim();
    }

    private List<ImportRecord.LinkItem> parseLinks(JsonNode node, String... keys) {
        JsonNode arr = null;
        for (String key : keys) {
            if (node.has(key) && node.path(key).isArray()) { arr = node.path(key); break; }
        }
        if (arr == null) return null;
        List<ImportRecord.LinkItem> list = new ArrayList<>();
        for (JsonNode item : arr) {
            if (item.isTextual()) {
                String u = item.asText("").trim();
                if (!u.isEmpty()) list.add(new ImportRecord.LinkItem(null, u, null));
            } else if (item.isObject()) {
                String u = text(item, "url", "链接", "网址");
                if (u != null) {
                    String t = text(item, "title", "name", "标题", "名称", "饭店", "餐厅", "店名", "source", "来源");
                    String n = text(item, "notes", "note", "备注");
                    list.add(new ImportRecord.LinkItem(t, u, n));
                }
            }
        }
        return list.isEmpty() ? null : list;
    }

    private Map<String, List<String>> tags(JsonNode node) {
        Map<String, List<String>> tags = new LinkedHashMap<>();
        JsonNode tagsNode = node.has("tags") ? node.path("tags") : node.path("标签");
        if (tagsNode.isObject()) {
            tagsNode.fields().forEachRemaining(entry -> {
                String type = tagType(entry.getKey());
                List<String> values = new ArrayList<>();
                JsonNode value = entry.getValue();
                if (value.isArray()) value.forEach(v -> addTagValue(values, v.asText()));
                else addTagValue(values, value.asText());
                if (!values.isEmpty()) tags.computeIfAbsent(type, k -> new ArrayList<>()).addAll(values);
            });
        } else if (tagsNode.isArray()) {
            for (JsonNode item : tagsNode) addTagValue(tags.computeIfAbsent("custom", k -> new ArrayList<>()), item.asText());
        }
        for (String[] alias : new String[][]{
                {"meal_time", "时间", "餐次", "时段"},
                {"dish_type", "属性", "类型", "分类"},
                {"main_ingredient", "主食材"},
                {"taste", "口味", "味道"},
                {"cuisine", "菜系"},
                {"custom", "自定义标签", "custom_tags"},
                {"special", "特殊需求"}}) {
            JsonNode value = null;
            for (String key : alias) if (node.has(key)) { value = node.path(key); break; }
            if (value == null || value.isNull()) continue;
            List<String> values = tags.computeIfAbsent(tagType(alias[0]), k -> new ArrayList<>());
            if (value.isArray()) value.forEach(v -> addTagValue(values, v.asText()));
            else {
                for (String v : splitList(value.asText())) addTagValue(values, v);
            }
        }
        return tags.isEmpty() ? null : tags;
    }

    private static String tagType(String raw) {
        String key = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "meal_time", "时间", "餐次", "时段" -> "meal_time";
            case "dish_type", "属性", "类型", "分类" -> "dish_type";
            case "main_ingredient", "主食材" -> "main_ingredient";
            case "taste", "口味", "味道" -> "taste";
            case "cuisine", "菜系" -> "cuisine";
            case "custom", "自定义", "自定义标签", "custom_tags" -> "custom";
            case "special", "特殊需求" -> "special";
            default -> "custom";
        };
    }

    // ---------- helpers ----------

    private static List<String> splitList(String value) {
        if (value == null) return List.of();
        return java.util.Arrays.stream(value.split("[、;；|\\n]"))
            .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static void addTagValue(List<String> values, String value) {
        if (value == null) return;
        String v = value.trim().replaceFirst("^#", "").trim();
        if (!v.isEmpty()) values.add(v);
    }

    private JsonNode firstNode(JsonNode record, String... keys) {
        for (String key : keys) {
            if (record.has(key) && !record.path(key).isNull()) return record.path(key);
        }
        return null;
    }

    private List<String> listField(JsonNode record, String... keys) {
        JsonNode node = firstNode(record, keys);
        if (node == null) return null;
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    String text = text(item, "name", "名称", "description", "url");
                    if (text != null) list.add(text);
                } else {
                    addTagValue(list, item.asText());
                }
            }
        } else {
            for (String v : splitList(node.asText())) addTagValue(list, v);
        }
        return list.isEmpty() ? null : list;
    }

    private String text(JsonNode node, String... keys) {
        for (String key : keys) {
            if (node.has(key) && !node.path(key).isNull()) {
                String v = node.path(key).asText("").trim();
                if (!v.isEmpty()) return v;
            }
        }
        return null;
    }

    private Boolean bool(JsonNode node, String... keys) {
        for (String key : keys) {
            if (node.has(key) && !node.path(key).isNull()) {
                JsonNode v = node.path(key);
                if (v.isBoolean()) return v.asBoolean();
                String s = v.asText("").trim().toLowerCase(Locale.ROOT);
                if (Set.of("true", "1", "yes", "是", "主料").contains(s)) return true;
                if (Set.of("false", "0", "no", "否", "辅料").contains(s)) return false;
            }
        }
        return null;
    }

    private Integer integer(JsonNode node, String... keys) {
        for (String key : keys) if (node.has(key) && !node.path(key).isNull()) {
            JsonNode v = node.path(key);
            if (v.isInt() || v.isLong()) return v.asInt();
            Integer parsed = parsePositiveInt(v.asText());
            if (parsed != null) return parsed;
        }
        return null;
    }

    private Integer parseMinutes(JsonNode node, String... keys) {
        for (String key : keys) if (node.has(key) && !node.path(key).isNull()) {
            JsonNode v = node.path(key);
            if (v.isInt() || v.isLong()) return v.asInt();
            Integer parsed = parseMinutesText(v.asText());
            if (parsed != null) return parsed;
        }
        return null;
    }

    private static Integer parseMinutesText(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        try { return Integer.parseInt(s); } catch (NumberFormatException ignored) { }
        var hourMin = java.util.regex.Pattern.compile("(\\d+)\\s*(?:小时|h|hr|hours?)\\s*(\\d+)?").matcher(s);
        if (hourMin.find()) {
            int h = Integer.parseInt(hourMin.group(1));
            int m = hourMin.group(2) == null ? 0 : Integer.parseInt(hourMin.group(2));
            return h * 60 + m;
        }
        var minOnly = java.util.regex.Pattern.compile("(\\d+)\\s*(?:分钟|分|min|mins|minutes?)?").matcher(s);
        if (minOnly.find()) return Integer.parseInt(minOnly.group(1));
        return null;
    }

    private Integer parseDifficulty(JsonNode node, String... keys) {
        for (String key : keys) if (node.has(key) && !node.path(key).isNull()) {
            JsonNode v = node.path(key);
            if (v.isInt() || v.isLong()) return v.asInt();
            Integer parsed = parseDifficultyText(v.asText());
            if (parsed != null) return parsed;
        }
        return null;
    }

    private static Integer parseDifficultyText(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        try { return Integer.parseInt(s); } catch (NumberFormatException ignored) { }
        return switch (s) {
            case "简单", "容易", "新手", "easy" -> 1;
            case "较易", "fairly easy" -> 2;
            case "适中", "中等", "普通", "medium", "moderate", "normal" -> 3;
            case "较难", "hard" -> 4;
            case "困难", "复杂", "very hard", "difficult" -> 5;
            default -> null;
        };
    }

    private static Integer parsePositiveInt(String raw) {
        if (raw == null || raw.isBlank()) return null;
        var m = java.util.regex.Pattern.compile("(\\d+)").matcher(raw.trim());
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    private static String parseVisibility(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "private", "仅自己可见", "私密", "私有" -> "private";
            case "group", "群组", "群组可见", "厨房", "私人厨房" -> "group";
            default -> null;
        };
    }
}
