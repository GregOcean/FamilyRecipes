package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.model.ImportRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 批量导入解析：JSON（推荐）、CSV/TSV（含从表格软件直接粘贴）、纯文本每行一个菜名。
 * 只有菜名是硬要求；其余字段缺失、类型不对都按“缺失”处理，不整批失败。
 */
@Component
public class ImportParser {
    public static final int MAX_ROWS = 500;
    private final ObjectMapper json = new ObjectMapper();

    public record ParseResult(String format, List<ImportRecord> records) { }

    public ParseResult parse(String filename, byte[] payload) {
        String text = new String(payload, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        String trimmed = text.trim();
        if (trimmed.isEmpty()) throw new ApiException(400, "文件是空的");
        if (trimmed.startsWith("{") || trimmed.startsWith("["))
            return new ParseResult("json", parseJson(trimmed));
        String firstLine = trimmed.lines().findFirst().orElse("");
        if (firstLine.contains("\t")) return new ParseResult("tsv", parseDelimited(text, '\t'));
        if (firstLine.contains(",") || firstLine.contains("，")) return new ParseResult("csv", parseDelimited(text, detectComma(text)));
        return new ParseResult("text", parseText(text));
    }

    // ---------- JSON ----------

    private List<ImportRecord> parseJson(String text) {
        JsonNode root;
        try {
            root = json.readTree(text);
        } catch (Exception e) {
            throw new ApiException(400, "JSON 格式不正确，请检查是否缺逗号/引号");
        }
        JsonNode list = root;
        if (root.isObject() && !root.has("name") && !root.has("菜名") && !root.has("名称") && !root.has("title")) {
            for (String key : List.of("recipes", "items", "data")) {
                if (root.path(key).isArray()) { list = root.path(key); break; }
            }
            if (list.isObject() && list == root) list = json.createArrayNode().add(root);
        }
        if (list.isObject()) list = json.createArrayNode().add(list);
        if (!list.isArray()) throw new ApiException(400, "JSON 需要是数组或 {\"recipes\":[...]} 结构");
        if (list.size() > MAX_ROWS) throw new ApiException(400, "一次最多导入 " + MAX_ROWS + " 条");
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
        r.setIngredients(ingredientListField(node, "ingredients", "食材", "用料", "材料", "配料"));
        r.setSteps(listField(node, "steps", "做法", "步骤", "instructions", "directions"));
        r.setNotes(text(node, "notes", "备注", "description", "描述"));
        r.setUrl(text(node, "url", "链接", "网址", "source_url", "做法链接"));
        r.setSource(text(node, "source", "来源"));
        r.setRestaurantUrl(text(node, "restaurant_url", "饭店链接", "外卖链接", "餐厅链接"));
        r.setRestaurantName(text(node, "restaurant_name", "restaurant", "饭店", "餐厅", "店名"));
        r.setRestaurantLinks(restaurantLinks(node));
        r.setImages(listField(node, "images", "图片"));
        r.setServings(integer(node, "servings", "份数"));
        r.setTags(tags(node));
        r.setRawJson(node.toString());
        return r;
    }

    private List<ImportRecord.RestaurantItem> restaurantLinks(JsonNode node) {
        JsonNode arr = null;
        for (String key : List.of("restaurant_links", "restaurants", "饭店链接列表")) {
            if (node.has(key) && node.path(key).isArray()) { arr = node.path(key); break; }
        }
        if (arr == null) return null;
        List<ImportRecord.RestaurantItem> list = new ArrayList<>();
        for (JsonNode item : arr) {
            if (item.isTextual()) {
                String u = item.asText("").trim();
                if (!u.isEmpty()) list.add(new ImportRecord.RestaurantItem(null, u, null));
            } else if (item.isObject()) {
                String u = text(item, "url", "链接", "网址");
                if (u != null) {
                    String t = text(item, "title", "name", "饭店", "餐厅", "店名", "名称");
                    String n = text(item, "notes", "note", "备注");
                    list.add(new ImportRecord.RestaurantItem(t, u, n));
                }
            }
        }
        return list.isEmpty() ? null : list;
    }

    /** tags 支持 {"meal_time":["早餐"],"dish_type":"汤"}，也支持中文键“时间/属性/口味/菜系”。 */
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
            for (JsonNode item : tagsNode) addTagValue(tags.computeIfAbsent("special", k -> new ArrayList<>()), item.asText());
        }
        // 顶层“时间/属性/餐次/口味/菜系”等简写也认
        for (String[] alias : new String[][]{
                {"meal_time", "时间", "餐次", "时段"},
                {"dish_type", "属性", "类型", "分类"},
                {"main_ingredient", "主食材"},
                {"taste", "口味", "味道"},
                {"cuisine", "菜系"},
                {"special", "特殊需求"}}) {
            JsonNode value = null;
            for (String key : alias) if (node.has(key)) { value = node.path(key); break; }
            if (value == null || value.isNull()) continue;
            List<String> values = tags.computeIfAbsent(tagType(alias[0]), k -> new ArrayList<>());
            if (value.isArray()) value.forEach(v -> addTagValue(values, v.asText()));
            else addTagValue(values, value.asText());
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
            case "custom" -> "custom";
            case "special", "特殊需求" -> "special";
            default -> "special";
        };
    }

    // ---------- CSV / TSV ----------

    private static char detectComma(String text) {
        String first = text.lines().findFirst().orElse("");
        return first.contains("，") && !first.contains(",") ? '，' : ',';
    }

    private List<ImportRecord> parseDelimited(String text, char delimiter) {
        List<List<String>> rows = rows(text, delimiter);
        if (rows.isEmpty()) throw new ApiException(400, "文件是空的");
        boolean hasHeader = false;
        for (int i = 0; i < rows.get(0).size(); i++) {
            if (field(rows.get(0).get(i)) == Field.NAME) { hasHeader = true; break; }
        }
        List<ImportRecord> records = new ArrayList<>();
        int start = hasHeader ? 1 : 0;
        if (rows.size() - start > MAX_ROWS) throw new ApiException(400, "一次最多导入 " + MAX_ROWS + " 条");
        for (int i = start; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            if (row.stream().allMatch(String::isBlank)) continue;
            ImportRecord r = new ImportRecord();
            if (hasHeader) {
                for (int c = 0; c < Math.min(row.size(), rows.get(0).size()); c++) {
                    applyCell(r, field(rows.get(0).get(c)), row.get(c));
                }
                // 表头没写菜名但第一列明显是菜名时兜底
                if (r.getName() == null && !row.isEmpty()) r.setName(row.get(0));
            } else {
                // 无表头：按位置猜 菜名 / 食材 / 属性 / 时间，和从表格直接粘贴一致
                r.setName(row.size() > 0 ? row.get(0) : null);
                if (row.size() > 1) r.setIngredients(splitList(row.get(1)));
                if (row.size() > 2) addTag(r, "dish_type", row.get(2));
                if (row.size() > 3) addTag(r, "meal_time", row.get(3));
                if (row.size() > 4) r.setNotes(row.get(4));
            }
            r.setRawJson(jsonList(row));
            records.add(r);
        }
        return records;
    }

    private enum Field {
        NAME, INGREDIENTS, STEPS, TAGS, NOTES, URL, RESTAURANT_URL, RESTAURANT_NAME,
        IMAGES, SERVINGS, MEAL_TIME, DISH_TYPE, TASTE, CUISINE, OTHER
    }

    private static Field field(String raw) {
        String h = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (h.isEmpty()) return Field.OTHER;
        if (h.matches("菜名|名称|名字|标题|name|title")) return Field.NAME;
        if (h.matches("食材|用料|材料|配料|ingredients")) return Field.INGREDIENTS;
        if (h.matches("做法|步骤|instructions|steps|directions")) return Field.STEPS;
        if (h.matches("标签|tags")) return Field.TAGS;
        if (h.matches("备注|notes|description|描述")) return Field.NOTES;
        if (h.matches("链接|网址|url|source_url|做法链接")) return Field.URL;
        if (h.matches("饭店链接|外卖链接|餐厅链接|restaurant_url")) return Field.RESTAURANT_URL;
        if (h.matches("饭店|餐厅|店名|restaurant_name|restaurant")) return Field.RESTAURANT_NAME;
        if (h.matches("图片|images")) return Field.IMAGES;
        if (h.matches("份数|servings")) return Field.SERVINGS;
        if (h.matches("时间|餐次|时段|meal_time")) return Field.MEAL_TIME;
        if (h.matches("属性|类型|分类|dish_type")) return Field.DISH_TYPE;
        if (h.matches("口味|味道|taste")) return Field.TASTE;
        if (h.matches("菜系|cuisine")) return Field.CUISINE;
        return Field.OTHER;
    }

    private void applyCell(ImportRecord r, Field field, String value) {
        if (value == null || value.isBlank()) return;
        switch (field) {
            case NAME -> r.setName(value.trim());
            case INGREDIENTS -> r.setIngredients(splitList(value));
            case STEPS -> r.setSteps(splitList(value));
            case NOTES -> r.setNotes(value.trim());
            case URL -> r.setUrl(value.trim());
            case RESTAURANT_URL -> r.setRestaurantUrl(value.trim());
            case RESTAURANT_NAME -> r.setRestaurantName(value.trim());
            case IMAGES -> r.setImages(splitList(value));
            case SERVINGS -> {
                try { r.setServings(Integer.parseInt(value.trim())); } catch (NumberFormatException ignored) { }
            }
            case MEAL_TIME -> addTag(r, "meal_time", value);
            case DISH_TYPE -> addTag(r, "dish_type", value);
            case TASTE -> addTag(r, "taste", value);
            case CUISINE -> addTag(r, "cuisine", value);
            case TAGS -> {
                // “早餐,汤”这种没有类型前缀的，按分隔符拆开后归到 special，用户可再改
                for (String v : splitList(value)) addTag(r, "special", v);
            }
            case OTHER -> { }
        }
    }

    private void addTag(ImportRecord r, String type, String value) {
        if (value == null || value.isBlank()) return;
        for (String v : splitList(value)) {
            if (v.isBlank()) continue;
            var tags = r.getTags();
            if (tags == null) { tags = new LinkedHashMap<>(); r.setTags(tags); }
            tags.computeIfAbsent(type, k -> new ArrayList<>()).add(v.trim());
        }
    }

    private List<ImportRecord> parseText(String text) {
        List<String> nonEmptyLines = text.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
        int start = 0;
        if (nonEmptyLines.size() > 1 && field(nonEmptyLines.get(0)) == Field.NAME) {
            start = 1; // 单列 CSV 带表头（如第一行是“菜名”）时跳过表头
        }
        List<ImportRecord> records = new ArrayList<>();
        for (int i = start; i < nonEmptyLines.size(); i++) {
            String t = nonEmptyLines.get(i);
            if (records.size() >= MAX_ROWS) throw new ApiException(400, "一次最多导入 " + MAX_ROWS + " 条");
            ImportRecord r = new ImportRecord();
            // “1. 红烧肉”“- 红烧肉” 这种列表前缀去掉
            r.setName(t.replaceFirst("^(\\d+[.、)]|-|•|·)\\s*", "").trim());
            r.setRawJson(jsonList(List.of(t)));
            records.add(r);
        }
        return records;
    }

    // ---------- helpers ----------

    private static List<String> splitList(String value) {
        if (value == null) return List.of();
        return java.util.Arrays.stream(value.split("[、;；|\\n]"))
            .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private String jsonList(List<String> cells) {
        try { return json.writeValueAsString(cells); } catch (Exception e) { return "[]"; }
    }

    private static void addTagValue(List<String> values, String value) {
        if (value == null) return;
        String v = value.trim();
        if (!v.isEmpty()) values.add(v);
    }

    private List<String> ingredientListField(JsonNode record, String... keys) {
        JsonNode node = null;
        for (String key : keys) {
            if (record.has(key) && !record.path(key).isNull()) { node = record.path(key); break; }
        }
        if (node == null || node.isNull()) return null;
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    String name = text(item, "name", "名称", "食材");
                    String amount = text(item, "amount", "用量", "quantity");
                    if (name != null) list.add(amount == null ? name : (name + " | " + amount));
                } else {
                    addTagValue(list, item.asText());
                }
            }
        } else {
            for (String v : splitList(node.asText())) addTagValue(list, v);
        }
        return list.isEmpty() ? null : list;
    }

    private List<String> listField(JsonNode record, String... keys) {
        JsonNode node = null;
        for (String key : keys) {
            if (record.has(key) && !record.path(key).isNull()) { node = record.path(key); break; }
        }
        if (node == null || node.isNull()) return null;
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isObject()) {
                    String text = text(item, "name", "名称", "description", "做法", "步骤");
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

    private Integer integer(JsonNode node, String... keys) {
        for (String key : keys) if (node.has(key)) {
            JsonNode v = node.path(key);
            if (v.isInt() || v.isLong()) return v.asInt();
            try { return Integer.parseInt(v.asText()); } catch (Exception ignored) { }
        }
        return null;
    }

    /** RFC4180 风格：支持引号内逗号/换行、双引号转义。 */
    private List<List<String>> rows(String text, char delimiter) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else quoted = false;
                } else cell.append(c);
            } else if (c == '"') quoted = true;
            else if (c == delimiter) { row.add(cell.toString()); cell.setLength(0); }
            else if (c == '\n') { row.add(cell.toString()); cell.setLength(0); rows.add(row); row = new ArrayList<>(); }
            else cell.append(c);
        }
        if (!cell.isEmpty() || !row.isEmpty()) { row.add(cell.toString()); rows.add(row); }
        return rows;
    }
}
