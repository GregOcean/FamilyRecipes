package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Kitchen;
import com.familyrecipes.model.Message;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 冰箱门手写公告板：按厨房共享同步文本与彩色马克笔区间，并在共享厨房内容变更时通知家庭群。 */
@Service
public class KitchenMemoService {
  private static final Set<String> ALLOWED_PENS =
      Set.of("charcoal", "terracotta", "amber", "forest", "indigo");

  @Autowired private JdbcTemplate db;
  @Autowired private KitchenService kitchens;
  @Autowired(required = false) private MessageService messages;

  public Map<String, Object> get(Long kitchenId, Long userId) {
    kitchens.requireMember(kitchenId, userId);
    var rows =
        db.query(
            "SELECT kitchen_id, content, spans_json, pen_key, updated_by, updated_at"
                + " FROM kitchen_memo WHERE kitchen_id = ?",
            (rs, n) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              m.put("kitchen_id", rs.getLong("kitchen_id"));
              m.put("content", rs.getString("content"));
              m.put("spans_json", rs.getString("spans_json"));
              m.put("pen_key", rs.getString("pen_key"));
              m.put("updated_by", rs.getObject("updated_by"));
              Timestamp ts = rs.getTimestamp("updated_at");
              m.put("updated_at", ts != null ? ts.toInstant().toString() : null);
              return m;
            },
            kitchenId);
    if (!rows.isEmpty()) return rows.get(0);
    Map<String, Object> empty = new LinkedHashMap<>();
    empty.put("kitchen_id", kitchenId);
    empty.put("content", "");
    empty.put("spans_json", "[]");
    empty.put("pen_key", "charcoal");
    empty.put("updated_by", null);
    empty.put("updated_at", null);
    return empty;
  }

  @Transactional
  public Map<String, Object> save(
      Long kitchenId, Long userId, String content, String spansJson, String penKey) {
    Kitchen kitchen = kitchens.requireMember(kitchenId, userId);
    String safeContent = content == null ? "" : content;
    if (safeContent.length() > 4000) {
      throw new ApiException(400, "公告板内容最多 4000 字");
    }
    String safeSpans = (spansJson == null || spansJson.isBlank()) ? "[]" : spansJson;
    if (safeSpans.length() > 32000) {
      throw new ApiException(400, "笔迹样式数据过长");
    }
    String safePen = (penKey != null && ALLOWED_PENS.contains(penKey)) ? penKey : "charcoal";

    List<String> prevRows =
        db.queryForList("SELECT content FROM kitchen_memo WHERE kitchen_id=?", String.class, kitchenId);
    String oldTrimmed = prevRows.isEmpty() || prevRows.get(0) == null ? "" : prevRows.get(0).trim();
    String newTrimmed = safeContent.trim();

    int updated =
        db.update(
            "UPDATE kitchen_memo SET content=?, spans_json=?, pen_key=?, updated_by=?, updated_at=CURRENT_TIMESTAMP"
                + " WHERE kitchen_id=?",
            safeContent,
            safeSpans,
            safePen,
            userId,
            kitchenId);
    if (updated == 0) {
      db.update(
          "INSERT INTO kitchen_memo(kitchen_id, content, spans_json, pen_key, updated_by)"
              + " VALUES(?,?,?,?,?)",
          kitchenId,
          safeContent,
          safeSpans,
          safePen,
          userId);
    }

    if (!newTrimmed.isEmpty() && !newTrimmed.equals(oldTrimmed)) {
      notifySharedGroupMemoChanged(kitchen, userId, newTrimmed);
    }
    return get(kitchenId, userId);
  }

  private void notifySharedGroupMemoChanged(Kitchen kitchen, Long userId, String newTrimmed) {
    if (messages == null || kitchen == null || kitchen.getGroupId() == null || userId == null) return;
    Long groupId = kitchen.getGroupId();
    try {
      Integer personal =
          db.queryForObject(
              "SELECT COALESCE(personal, 0) FROM group_chat WHERE id = ?", Integer.class, groupId);
      if (personal != null && personal != 0) return;

      List<String> names =
          db.queryForList(
              "SELECT COALESCE(NULLIF(TRIM(gm.nickname), ''), u.username, '家人')"
                  + " FROM user u LEFT JOIN group_member gm ON gm.group_id = ? AND gm.user_id = u.id"
                  + " WHERE u.id = ?",
              String.class,
              groupId,
              userId);
      String actorName = names.isEmpty() ? "家人" : names.get(0);
      String compact = newTrimmed.replaceAll("\\s*\\n+\\s*", " · ");
      if (compact.length() > 140) compact = compact.substring(0, 140) + "…";
      String linkTag = "familyrecipes://memo/" + kitchen.getId();
      String body =
          "公告板：📌 "
              + actorName
              + " 更新了冰箱留言\n"
              + compact
              + "\n"
              + linkTag;

      // 90 秒内同一成员连续微调同一块公告板时原地刷新上一条卡片正文，避免连发多条打扰家人
      List<Long> recentMsgIds =
          db.queryForList(
              "SELECT id FROM message"
                  + " WHERE group_id = ? AND sender_id = ?"
                  + " AND created_at >= ?"
                  + " AND content LIKE ?"
                  + " ORDER BY id DESC LIMIT 1",
              Long.class,
              groupId,
              userId,
              Timestamp.from(java.time.Instant.now().minusSeconds(90)),
              "%" + linkTag);
      if (!recentMsgIds.isEmpty()) {
        db.update("UPDATE message SET content = ? WHERE id = ?", body, recentMsgIds.get(0));
      } else {
        messages.sendMessage(groupId, userId, body, Message.MessageType.text, null);
      }
    } catch (Exception ignored) {
    }
  }
}
