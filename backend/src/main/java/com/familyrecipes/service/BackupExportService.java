package com.familyrecipes.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 生成单文件 HTML 数据备份：菜谱（含缩略图）、喜好/忌口、标签、好友、群组、常用品、做菜记录、菜单。
 * 图片以缩小后的 data URI 内嵌，文件离开服务器也能直接打开查看。
 */
@Service
public class BackupExportService {
    private static final int MAX_RECIPES = 300;
    private static final int MAX_COOKING_ROWS = 200;
    private static final int THUMB_WIDTH = 360;

    @Autowired private JdbcTemplate db;
    @Autowired private com.fasterxml.jackson.databind.ObjectMapper json;
    @Value("${file.upload-dir}") private String uploadDir;
    @Value("${file.base-url}") private String baseUrl;

    public String export(long userId, boolean english) {
        Map<String, Object> user = db.queryForMap("SELECT id,email,username,created_at FROM user WHERE id=?", userId);
        List<Map<String, Object>> recipes = db.queryForList(
                "SELECT id,name,description,cover_image,cooking_time,difficulty,created_at FROM recipe " +
                "WHERE creator_id=? AND deleted_at IS NULL ORDER BY id DESC LIMIT " + MAX_RECIPES, userId);

        Map<Long, List<String>> ingredients = new LinkedHashMap<>();
        db.queryForList("SELECT ri.recipe_id,i.name,ri.amount FROM recipe_ingredient ri JOIN ingredient i ON i.id=ri.ingredient_id " +
                "JOIN recipe r ON r.id=ri.recipe_id WHERE r.creator_id=? AND r.deleted_at IS NULL ORDER BY ri.recipe_id,ri.is_main DESC,ri.id", userId)
            .forEach(row -> ingredients.computeIfAbsent(((Number) row.get("recipe_id")).longValue(), k -> new ArrayList<>())
                .add(str(row.get("name")) + (str(row.get("amount")).isEmpty() ? "" : " " + str(row.get("amount")))));

        Map<Long, List<String>> steps = new LinkedHashMap<>();
        db.queryForList("SELECT s.recipe_id,s.step_number,s.description FROM cooking_step s JOIN recipe r ON r.id=s.recipe_id " +
                "WHERE r.creator_id=? AND r.deleted_at IS NULL ORDER BY s.recipe_id,s.step_number", userId)
            .forEach(row -> steps.computeIfAbsent(((Number) row.get("recipe_id")).longValue(), k -> new ArrayList<>())
                .add(str(row.get("description"))));

        Map<Long, List<Map<String, Object>>> restaurantLinks = new LinkedHashMap<>();
        db.queryForList("SELECT rl.recipe_id,rl.title,rl.url,rl.notes FROM recipe_restaurant_link rl JOIN recipe r ON r.id=rl.recipe_id " +
                "WHERE r.creator_id=? AND r.deleted_at IS NULL ORDER BY rl.recipe_id,rl.sort_order,rl.id", userId)
            .forEach(row -> restaurantLinks.computeIfAbsent(((Number) row.get("recipe_id")).longValue(), k -> new ArrayList<>())
                .add(row));

        List<Map<String, Object>> favorites = db.queryForList(
                "SELECT r.name,f.created_at FROM user_favorite f JOIN recipe r ON r.id=f.recipe_id WHERE f.user_id=? ORDER BY f.created_at DESC", userId);
        List<Map<String, Object>> likes = db.queryForList(
                "SELECT r.name,l.created_at FROM user_recipe_like l JOIN recipe r ON r.id=l.recipe_id WHERE l.user_id=? ORDER BY l.created_at DESC", userId);
        List<Map<String, Object>> dislikes = db.queryForList(
                "SELECT r.name,d.created_at FROM user_dislike d JOIN recipe r ON r.id=d.recipe_id WHERE d.user_id=? ORDER BY d.created_at DESC", userId);
        List<Map<String, Object>> preferences = db.queryForList(
                "SELECT p.kind,p.ingredient_name,p.note,p.recipe_name,p.created_at,u.username AS author FROM user_preference p " +
                "LEFT JOIN user u ON u.id=p.author_id WHERE p.user_id=? AND p.deleted_at IS NULL ORDER BY p.created_at", userId);
        List<Map<String, Object>> tags = db.queryForList(
                "SELECT t.text,g.name AS group_name,u.username AS author,t.created_at FROM user_tag t " +
                "JOIN group_chat g ON g.id=t.group_id JOIN user u ON u.id=t.author_id WHERE t.target_user_id=? ORDER BY t.created_at", userId);
        List<Map<String, Object>> friends = db.queryForList(
                "SELECT u.username,f.nickname,f.created_at FROM friendship f JOIN user u ON u.id=f.friend_id " +
                "WHERE f.user_id=? AND f.status='accepted' ORDER BY u.username", userId);
        List<Map<String, Object>> groups = db.queryForList(
                "SELECT g.id,g.name,g.member_count,gm.nickname,gm.joined_at FROM group_member gm JOIN group_chat g ON g.id=gm.group_id " +
                "WHERE gm.user_id=? ORDER BY g.id", userId);
        Map<Long, List<String>> groupMembers = new LinkedHashMap<>();
        db.queryForList("SELECT gm.group_id,COALESCE(NULLIF(gm.nickname,''),u.username) AS name FROM group_member gm " +
                "JOIN user u ON u.id=gm.user_id WHERE gm.group_id IN (SELECT group_id FROM group_member WHERE user_id=?) ORDER BY gm.group_id,gm.id", userId)
            .forEach(row -> groupMembers.computeIfAbsent(((Number) row.get("group_id")).longValue(), k -> new ArrayList<>()).add(str(row.get("name"))));
        List<Map<String, Object>> staples = db.queryForList(
                "SELECT s.name,s.brand,s.notes,s.purchase_links,s.updated_at,k.name AS kitchen FROM kitchen_staple s JOIN kitchen k ON k.id=s.kitchen_id " +
                "WHERE s.deleted=FALSE AND k.group_id IN (SELECT group_id FROM group_member WHERE user_id=?) ORDER BY s.id", userId);
        List<Map<String, Object>> cooking = db.queryForList(
                "SELECT r.name,h.cooked_at,h.rating,h.notes FROM cooking_history h JOIN recipe r ON r.id=h.recipe_id " +
                "WHERE h.user_id=? ORDER BY h.cooked_at DESC LIMIT " + MAX_COOKING_ROWS, userId);
        List<Map<String, Object>> meals = db.queryForList(
                "SELECT title,kind,meal_date,meal,dishes,updated_at FROM meal_arrangement WHERE owner_id=? ORDER BY updated_at DESC LIMIT 200", userId);

        int recipeCount = db.queryForObject("SELECT COUNT(*) FROM recipe WHERE creator_id=? AND deleted_at IS NULL", Integer.class, userId);
        int cookedCount = db.queryForObject("SELECT COUNT(*) FROM cooking_history WHERE user_id=?", Integer.class, userId);

        String t = english ? "en" : "zh";
        StringBuilder b = new StringBuilder(64 * 1024);
        b.append("<!doctype html><html lang=\"").append(english ? "en" : "zh-CN").append("\"><head><meta charset=\"utf-8\">")
         .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
         .append("<title>").append(esc(english ? "Family Recipes backup" : "家肴数据备份")).append("</title><style>")
         .append("body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC',sans-serif;background:#fbf6ee;color:#3b2f28;margin:0;padding:24px 16px;line-height:1.6}")
         .append(".wrap{max-width:880px;margin:0 auto}h1{font-size:26px;margin:0 0 6px}h2{font-size:20px;margin:36px 0 10px;padding-bottom:6px;border-bottom:2px solid #e8ddcb}")
         .append(".meta{color:#8a7a6d;font-size:13px}.card{background:#fff;border:1px solid #eadfce;border-radius:14px;padding:16px 18px;margin:12px 0}")
         .append("img{max-width:100%;border-radius:10px;display:block;margin:8px 0}.muted{color:#8a7a6d}")
         .append("table{border-collapse:collapse;width:100%;font-size:14px}td,th{border-bottom:1px solid #f0e8dc;padding:7px 6px;text-align:left;vertical-align:top}")
         .append("th{color:#8a7a6d;font-weight:600}.tag{display:inline-block;background:#fdeee2;color:#a34c22;border-radius:999px;padding:1px 9px;margin:2px 4px 2px 0;font-size:12px}")
         .append("@media print{body{background:#fff}.card{break-inside:avoid}}</style></head><body><div class=\"wrap\">");

        b.append("<h1>").append(esc(english ? "Family Recipes — my backup" : "家肴 — 我的数据备份")).append("</h1>")
         .append("<p class=\"meta\">").append(esc(str(user.get("username")))).append(" · ").append(esc(str(user.get("email"))))
         .append(" · ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append("</p>")
         .append("<div class=\"card\"><strong>").append(english ? "Overview" : "概览").append("</strong><br>")
         .append(english
                 ? "Recipes: " + recipeCount + " · Cooking records: " + cookedCount + " · Friends: " + friends.size()
                   + " · Groups: " + groups.size() + " · Staples: " + staples.size()
                 : "菜谱 " + recipeCount + " 道 · 做菜记录 " + cookedCount + " 次 · 好友 " + friends.size()
                   + " 位 · 群组 " + groups.size() + " 个 · 常用品 " + staples.size() + " 项")
         .append("<br><span class=\"muted\">").append(english
                 ? "Images are embedded as small previews; the server keeps full resolution copies."
                 : "图片以缩小预览内嵌，原图仍保留在服务器。")
         .append("</span></div>");

        b.append("<h2>").append(english ? "My recipes" : "我的菜谱").append("</h2>");
        if (recipes.isEmpty()) b.append("<p class=\"muted\">").append(english ? "No recipes yet." : "还没有菜谱。").append("</p>");
        for (Map<String, Object> recipe : recipes) {
            long id = ((Number) recipe.get("id")).longValue();
            b.append("<div class=\"card\"><strong>").append(esc(str(recipe.get("name")))).append("</strong>");
            String cover = thumbnail(str(recipe.get("cover_image")));
            if (!cover.isEmpty()) b.append("<img src=\"").append(cover).append("\" alt=\"\">");
            if (!str(recipe.get("description")).isEmpty()) b.append("<p>").append(nl(esc(str(recipe.get("description"))))).append("</p>");
            List<String> ing = ingredients.getOrDefault(id, List.of());
            if (!ing.isEmpty()) {
                b.append("<p><span class=\"muted\">").append(english ? "Ingredients" : "食材").append("：</span>");
                for (String item : ing) b.append("<span class=\"tag\">").append(esc(item)).append("</span>");
                b.append("</p>");
            }
            List<String> stepList = steps.getOrDefault(id, List.of());
            if (!stepList.isEmpty()) {
                b.append("<p><span class=\"muted\">").append(english ? "Steps" : "步骤").append("：</span></p><ol>");
                for (String step : stepList) b.append("<li>").append(nl(esc(step))).append("</li>");
                b.append("</ol>");
            }
            List<Map<String, Object>> rLinks = restaurantLinks.getOrDefault(id, List.of());
            if (!rLinks.isEmpty()) {
                b.append("<p><span class=\"muted\">").append(english ? "Restaurant / delivery links" : "饭店 / 外卖链接").append("：</span><br>");
                for (Map<String, Object> rl : rLinks) {
                    b.append("· <a href=\"").append(esc(str(rl.get("url")))).append("\">")
                     .append(esc(str(rl.get("title")))).append("</a>");
                    if (!str(rl.get("notes")).isEmpty()) b.append(" — ").append(esc(str(rl.get("notes"))));
                    b.append("<br>");
                }
                b.append("</p>");
            }
            b.append("</div>");
        }

        b.append("<h2>").append(english ? "Favorites and reactions" : "收藏与喜好").append("</h2><div class=\"card\">");
        appendNames(b, english ? "Saved" : "收藏", favorites, "name");
        appendNames(b, english ? "Liked" : "喜欢", likes, "name");
        appendNames(b, english ? "Disliked" : "不喜欢", dislikes, "name");
        if (!preferences.isEmpty()) {
            b.append("<p><span class=\"muted\">").append(english ? "Preferences" : "口味偏好").append("：</span><br>");
            for (Map<String, Object> p : preferences) {
                b.append("· ").append(esc(str(p.get("kind")))).append(" ")
                 .append(esc(str(p.get("ingredient_name")))).append(" ")
                 .append(esc(str(p.get("recipe_name")))).append(" ")
                 .append(esc(str(p.get("note"))));
                if (!str(p.get("author")).isEmpty()) b.append(" <span class=\"muted\">(").append(esc(str(p.get("author")))).append(")</span>");
                b.append("<br>");
            }
            b.append("</p>");
        }
        b.append("</div>");

        b.append("<h2>").append(english ? "Group tags on me" : "群里的我").append("</h2><div class=\"card\">");
        if (tags.isEmpty()) b.append("<p class=\"muted\">").append(english ? "No tags." : "暂无标签。").append("</p>");
        for (Map<String, Object> tag : tags) {
            b.append("<p><span class=\"tag\">").append(esc(str(tag.get("text")))).append("</span> ")
             .append(esc(str(tag.get("author")))).append(" · ").append(esc(str(tag.get("group_name"))))
             .append("</p>");
        }
        b.append("</div>");

        b.append("<h2>").append(english ? "Friends and groups" : "好友与群组").append("</h2><div class=\"card\">");
        if (friends.isEmpty()) b.append("<p class=\"muted\">").append(english ? "No friends yet." : "还没有好友。").append("</p>");
        for (Map<String, Object> friend : friends) {
            b.append("<p>").append(esc(str(friend.get("username"))));
            if (!str(friend.get("nickname")).isEmpty()) b.append(" <span class=\"muted\">(").append(esc(str(friend.get("nickname")))).append(")</span>");
            b.append("</p>");
        }
        b.append("<p class=\"muted\">").append(english ? "Groups" : "群组").append("</p>");
        for (Map<String, Object> g : groups) {
            b.append("<p><strong>").append(esc(str(g.get("name")))).append("</strong> <span class=\"muted\">")
             .append(english ? "members" : "成员").append("：").append(esc(String.join("、", groupMembers.getOrDefault(((Number) g.get("id")).longValue(), List.of()))))
             .append("</span></p>");
        }
        b.append("</div>");

        b.append("<h2>").append(english ? "Kitchen staples" : "厨房常用品").append("</h2><div class=\"card\">");
        if (staples.isEmpty()) b.append("<p class=\"muted\">").append(english ? "None yet." : "暂无常用品。").append("</p>");
        for (Map<String, Object> s : staples) {
            b.append("<p>").append(esc(str(s.get("name"))));
            if (!str(s.get("brand")).isEmpty()) b.append(" <span class=\"muted\">").append(esc(str(s.get("brand")))).append("</span>");
            if (!str(s.get("notes")).isEmpty()) b.append(" — ").append(esc(str(s.get("notes"))));
            var pLinks = StapleService.parsePurchaseLinksJson(json, str(s.get("purchase_links")));
            for (var pl : pLinks) {
                b.append("<br>· <a href=\"").append(esc(pl.url())).append("\">").append(esc(pl.title())).append("</a>");
                if (pl.notes() != null && !pl.notes().isBlank()) b.append(" <span class=\"muted\">(").append(esc(pl.notes())).append(")</span>");
            }
            b.append("</p>");
        }
        b.append("</div>");

        b.append("<h2>").append(english ? "Cooking records" : "做菜记录").append("</h2><div class=\"card\">");
        if (cooking.isEmpty()) b.append("<p class=\"muted\">").append(english ? "Nothing cooked yet." : "还没有做菜记录。").append("</p>");
        else {
            b.append("<table><tr><th>").append(english ? "Date" : "日期").append("</th><th>").append(english ? "Dish" : "菜")
             .append("</th><th>").append(english ? "Rating" : "评分").append("</th><th>").append(english ? "Note" : "笔记").append("</th></tr>");
            for (Map<String, Object> row : cooking) {
                String cookedAt = str(row.get("cooked_at"));
                b.append("<tr><td>").append(esc(cookedAt.length() > 10 ? cookedAt.substring(0, 10) : cookedAt))
                 .append("</td><td>").append(esc(str(row.get("name"))))
                 .append("</td><td>").append(row.get("rating") == null ? "" : esc(str(row.get("rating"))))
                 .append("</td><td>").append(esc(str(row.get("notes")))).append("</td></tr>");
            }
            b.append("</table>");
        }
        b.append("</div>");

        b.append("<h2>").append(english ? "Menus and prep" : "菜单与备菜").append("</h2><div class=\"card\">");
        if (meals.isEmpty()) b.append("<p class=\"muted\">").append(english ? "No menus yet." : "还没有菜单。").append("</p>");
        for (Map<String, Object> meal : meals) {
            b.append("<p><strong>").append(esc(str(meal.get("title")))).append("</strong> <span class=\"muted\">")
             .append(esc(str(meal.get("meal_date")))).append(" ").append(esc(str(meal.get("meal")))).append("</span><br>")
             .append(esc(dishNames(str(meal.get("dishes"))))).append("</p>");
        }
        b.append("</div>");

        b.append("<p class=\"meta\">").append(english
                ? "Generated by Family Recipes. Keep this file private."
                : "由家肴生成，本文件包含个人数据，请妥善保管。")
             .append("</p></div></body></html>");
        return b.toString();
    }

    private void appendNames(StringBuilder b, String label, List<Map<String, Object>> rows, String key) {
        if (rows.isEmpty()) return;
        b.append("<p><span class=\"muted\">").append(esc(label)).append("：</span>");
        for (Map<String, Object> row : rows) b.append("<span class=\"tag\">").append(esc(str(row.get(key)))).append("</span>");
        b.append("</p>");
    }

    /** 把封面图缩到 360px 宽的 JPEG data URI；读取失败时退回空串，不影响整体导出。 */
    private String thumbnail(String url) {
        try {
            String filename = filename(url);
            if (filename.isEmpty()) return "";
            File file = Path.of(uploadDir).toAbsolutePath().normalize().resolve(filename).toFile();
            if (!file.isFile()) return "";
            BufferedImage source = ImageIO.read(file);
            if (source == null) return "";
            int width = Math.min(source.getWidth(), THUMB_WIDTH);
            int height = Math.max(1, Math.round(source.getHeight() * (width / (float) source.getWidth())));
            BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = target.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, java.awt.Color.WHITE, null);
            g.dispose();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(target, "jpeg", out)) return "";
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception ignored) {
            return "";
        }
    }

    private String filename(String url) {
        String value = str(url);
        int marker = value.indexOf("/api/upload/files/");
        String name = marker >= 0 ? value.substring(marker + "/api/upload/files/".length()) : "";
        return name.matches("[a-f0-9-]{36}\\.png") ? name : "";
    }

    /** dishes JSON 里通常有 name 字段，尽力提取菜名用于展示。 */
    private String dishNames(String dishesJson) {
        try {
            var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(dishesJson);
            List<String> names = new ArrayList<>();
            if (node.isArray()) for (var item : node) {
                String name = item.path("name").asText(item.path("dish").asText(""));
                if (!name.isEmpty()) names.add(name);
            }
            return String.join("、", names);
        } catch (Exception e) {
            return "";
        }
    }

    private static String str(Object value) { return value == null ? "" : value.toString(); }
    private static String esc(String value) { return HtmlUtils.htmlEscape(value == null ? "" : value); }
    private static String nl(String escaped) { return escaped.replace("\r\n", "\n").replace("\n", "<br>"); }
}
