package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class TrashService {
    private final JdbcTemplate db;
    private final MediaService media;
    @Value("${file.base-url:}") private String mediaBase;
    public TrashService(JdbcTemplate db, MediaService media) { this.db = db; this.media = media; }

    public record Entry(String type, String id, String title, String subtitle, String imageUrl, String deletedAt) {}

    public List<Entry> list(Long userId) {
        List<Entry> out = new ArrayList<>();
        db.query("SELECT id,name,cover_image,deleted_at FROM recipe WHERE creator_id=? AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY) ORDER BY deleted_at DESC",
            (RowCallbackHandler) rs -> out.add(new Entry("recipe", String.valueOf(rs.getLong("id")), rs.getString("name"), "",
                rs.getString("cover_image"), time(rs.getTimestamp("deleted_at")))), userId);
        db.query("SELECT id,kind,ingredient_name,note,deleted_at FROM user_preference WHERE user_id=? AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY) ORDER BY deleted_at DESC",
            (RowCallbackHandler) rs -> {
                String name = rs.getString("ingredient_name");
                String note = rs.getString("note");
                out.add(new Entry("preference", String.valueOf(rs.getLong("id")),
                    name == null || name.isBlank() ? note : name,
                    name == null || name.isBlank() ? "" : note, null, time(rs.getTimestamp("deleted_at"))));
            }, userId);
        db.query("SELECT f.id,COALESCE(NULLIF(f.display_name,''),i.name) title,i.name ingredient,f.image_url,f.updated_at " +
                "FROM fridge_item f LEFT JOIN ingredient i ON i.id=f.ingredient_id " +
                "WHERE f.status='deleted' AND f.updated_at > DATE_SUB(NOW(), INTERVAL 1 DAY) " +
                "AND EXISTS(SELECT 1 FROM kitchen k JOIN group_member gm ON gm.group_id=k.group_id WHERE k.id=f.kitchen_id AND gm.user_id=?) " +
                "ORDER BY f.updated_at DESC",
            (RowCallbackHandler) rs -> out.add(new Entry("fridge", String.valueOf(rs.getLong("id")), rs.getString("title"),
                rs.getString("ingredient"), rs.getString("image_url"), time(rs.getTimestamp("updated_at")))), userId);
        db.query("SELECT s.id,s.name,s.brand,s.images,s.deleted_at FROM kitchen_staple s " +
                "WHERE s.deleted=TRUE AND s.deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY) " +
                "AND EXISTS(SELECT 1 FROM kitchen k JOIN group_member gm ON gm.group_id=k.group_id WHERE k.id=s.kitchen_id AND gm.user_id=?) " +
                "ORDER BY s.deleted_at DESC",
            (RowCallbackHandler) rs -> out.add(new Entry("staple", String.valueOf(rs.getLong("id")), rs.getString("name"),
                rs.getString("brand"), firstImage(rs.getString("images")), time(rs.getTimestamp("deleted_at")))), userId);
        db.query("SELECT filename,category,deleted_at FROM media_file WHERE owner_id=? AND deleted_at IS NOT NULL AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY) ORDER BY deleted_at DESC",
            (RowCallbackHandler) rs -> out.add(new Entry("image", rs.getString("filename"), rs.getString("filename"),
                rs.getString("category"), mediaBase + rs.getString("filename"), time(rs.getTimestamp("deleted_at")))), userId);
        out.sort((a, b) -> b.deletedAt().compareTo(a.deletedAt()));
        return out;
    }

    public void restore(String type, String id, Long userId) {
        switch (type) {
            case "recipe" -> update("UPDATE recipe SET deleted_at=NULL WHERE id=? AND creator_id=? AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY)", id, userId);
            case "preference" -> update("UPDATE user_preference SET deleted_at=NULL WHERE id=? AND user_id=? AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY)", id, userId);
            case "fridge" -> update("UPDATE fridge_item SET status='normal' WHERE id=? AND status='deleted' AND updated_at > DATE_SUB(NOW(), INTERVAL 1 DAY) " +
                "AND EXISTS(SELECT 1 FROM kitchen k JOIN group_member gm ON gm.group_id=k.group_id WHERE k.id=fridge_item.kitchen_id AND gm.user_id=?)", id, userId);
            case "staple" -> update("UPDATE kitchen_staple SET deleted=FALSE,deleted_at=NULL WHERE id=? AND deleted=TRUE AND deleted_at > DATE_SUB(NOW(), INTERVAL 1 DAY) " +
                "AND EXISTS(SELECT 1 FROM kitchen k JOIN group_member gm ON gm.group_id=k.group_id WHERE k.id=kitchen_staple.kitchen_id AND gm.user_id=?)", id, userId);
            case "image" -> media.changeTrash(id, userId, true);
            default -> throw new ApiException(400, "Unknown trash type");
        }
    }

    private void update(String sql, String id, Long userId) {
        try {
            if (db.update(sql, Long.parseLong(id), userId) != 1) throw new ApiException(404, "Item is no longer recoverable");
        } catch (NumberFormatException e) {
            throw new ApiException(400, "Invalid item");
        }
    }

    private static String time(Timestamp value) { return value == null ? "" : value.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME); }
    private static String firstImage(String images) {
        if (images == null || images.isBlank()) return null;
        try {
            List<String> values = new com.fasterxml.jackson.databind.ObjectMapper().readValue(images, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});
            return values.isEmpty() ? null : values.get(0);
        } catch (Exception e) { return null; }
    }
}
