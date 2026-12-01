package com.familyrecipes.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.familyrecipes.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class PublicPreferenceService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public PublicPreferenceService(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    public record ShareRequest(List<Long> ids) {}
    public record ShareResponse(String token, String path) {}
    public record Item(Long id, String kind, String name, String note, String recipeName) {}
    public record Profile(String ownerName, String avatar, List<Item> items, String createdAt) {}

    public ShareResponse share(List<Long> ids, Long userId) {
        if (ids == null || ids.isEmpty()) throw new ApiException(400, "Choose at least one preference");
        if (ids.size() > 200) throw new ApiException(400, "Too many preferences");
        List<Long> unique = new ArrayList<>(new LinkedHashSet<>(ids));
        String placeholders = String.join(",", Collections.nCopies(unique.size(), "?"));
        Object[] args = new Object[unique.size() + 1];
        args[0] = userId;
        for (int i = 0; i < unique.size(); i++) args[i + 1] = unique.get(i);
        List<Item> items = db.query(
            "SELECT id,kind,ingredient_name,note,recipe_name FROM user_preference " +
            "WHERE user_id=? AND deleted_at IS NULL AND id IN (" + placeholders + ") " +
            "ORDER BY kind,id", (rs, n) -> new Item(rs.getLong("id"), rs.getString("kind"),
                rs.getString("ingredient_name"), rs.getString("note"), rs.getString("recipe_name")), args);
        if (items.size() != unique.size()) throw new ApiException(404, "Some preferences are no longer available");
        List<Map<String,Object>> users = db.query("SELECT username,avatar FROM user WHERE id=?", (rs, n) -> {
            Map<String,Object> u = new LinkedHashMap<>();
            u.put("username", rs.getString("username"));
            u.put("avatar", rs.getString("avatar"));
            return u;
        }, userId);
        if (users.isEmpty()) throw new ApiException(404, "User not found");
        String owner = String.valueOf(users.get(0).getOrDefault("username", "Family"));
        String avatar = users.get(0).get("avatar") == null ? "" : String.valueOf(users.get(0).get("avatar"));
        Profile profile = new Profile(owner, avatar, items,
            LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        String token = UUID.randomUUID().toString().replace("-", "");
        try {
            db.update("INSERT INTO public_preference_share(owner_id,token,payload) VALUES(?,?,?)",
                userId, token, json.writeValueAsString(profile));
        } catch (Exception e) {
            throw new ApiException(500, "Could not create share link", e);
        }
        return new ShareResponse(token, "/public-preferences.html?token=" + token);
    }

    public Profile view(String token) {
        if (token == null || !token.matches("[0-9a-f]{32}")) throw new ApiException(404, "Share not found");
        List<String> rows = db.query("SELECT payload FROM public_preference_share WHERE token=?",
            (rs, n) -> rs.getString("payload"), token);
        if (rows.isEmpty()) throw new ApiException(404, "Share not found");
        try {
            return json.readValue(rows.get(0), Profile.class);
        } catch (Exception e) {
            throw new ApiException(500, "Could not read share", e);
        }
    }
}
