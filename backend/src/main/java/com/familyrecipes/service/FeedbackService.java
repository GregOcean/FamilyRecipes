package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用户问题反馈与 Bug Report 服务：支持登录用户与未登录访客提交，后台可查看并回复。 */
@Service
public class FeedbackService {
  private static final Set<String> CATEGORIES = Set.of("bug", "suggestion", "other");
  private static final Set<String> STATUSES = Set.of("open", "resolved");

  private final Map<String, Deque<Long>> rateWindows = new ConcurrentHashMap<>();

  @Autowired private JdbcTemplate db;
  @Autowired private ObjectMapper json;

  public record SubmitInput(
      String category,
      String content,
      List<String> images,
      String contact,
      String appVersion,
      String deviceInfo) {}

  @Transactional
  public Map<String, Object> submit(Long userId, String clientAddress, SubmitInput input) {
    if (input == null) throw new ApiException(400, "反馈内容不能为空 / Feedback cannot be empty");
    String content = input.content() == null ? "" : input.content().trim();
    if (content.length() < 4 || content.length() > 2000) {
      throw new ApiException(400, "请填写 4～2000 字的问题描述 / Please enter 4–2000 characters");
    }
    checkRateLimit(userId != null ? "u:" + userId : "ip:" + (clientAddress == null ? "" : clientAddress));

    String cat =
        input.category() != null && CATEGORIES.contains(input.category().trim().toLowerCase(Locale.ROOT))
            ? input.category().trim().toLowerCase(Locale.ROOT)
            : "bug";
    String contact = trimMax(input.contact(), 120);
    String appVersion = trimMax(input.appVersion(), 40);
    String deviceInfo = trimMax(input.deviceInfo(), 160);

    List<String> cleanImages = new ArrayList<>();
    if (input.images() != null) {
      for (String rawUrl : input.images()) {
        if (rawUrl == null || rawUrl.isBlank()) continue;
        String u = rawUrl.trim();
        if (u.length() <= 300 && (u.startsWith("/api/upload/") || u.startsWith("https://") || u.startsWith("http://"))) {
          cleanImages.add(u);
        }
        if (cleanImages.size() >= 3) break;
      }
    }
    String imagesJson;
    try {
      imagesJson = json.writeValueAsString(cleanImages);
    } catch (Exception e) {
      imagesJson = "[]";
    }

    String finalImagesJson = imagesJson;
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    db.update(
        c -> {
          var ps =
              c.prepareStatement(
                  "INSERT INTO user_feedback(user_id, category, content, images_json, contact, app_version, device_info, status)"
                      + " VALUES(?,?,?,?,?,?,?,'open')",
                  java.sql.Statement.RETURN_GENERATED_KEYS);
          ps.setObject(1, userId);
          ps.setString(2, cat);
          ps.setString(3, content);
          ps.setString(4, finalImagesJson);
          ps.setString(5, contact);
          ps.setString(6, appVersion);
          ps.setString(7, deviceInfo);
          return ps;
        },
        key);
    Long id = key.getKey() != null ? key.getKey().longValue() : 0L;
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", id);
    out.put("status", "open");
    return out;
  }

  public List<Map<String, Object>> myFeedback(Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
    return db.query(
        "SELECT id, category, content, images_json, contact, app_version, status, admin_reply, created_at, updated_at"
            + " FROM user_feedback WHERE user_id = ? ORDER BY id DESC LIMIT 30",
        (rs, n) -> {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", rs.getLong("id"));
          m.put("category", rs.getString("category"));
          m.put("content", rs.getString("content"));
          m.put("images", parseImages(rs.getString("images_json")));
          m.put("contact", rs.getString("contact"));
          m.put("app_version", rs.getString("app_version"));
          m.put("status", rs.getString("status"));
          m.put("admin_reply", rs.getString("admin_reply"));
          Timestamp created = rs.getTimestamp("created_at");
          m.put("created_at", created != null ? created.toInstant().toString() : null);
          return m;
        },
        userId);
  }

  public List<Map<String, Object>> adminList(String statusFilter) {
    String st = statusFilter == null ? "" : statusFilter.trim().toLowerCase(Locale.ROOT);
    boolean filterStatus = STATUSES.contains(st);
    String sql =
        "SELECT f.id, f.user_id, u.username, u.email, f.category, f.content, f.images_json,"
            + " f.contact, f.app_version, f.device_info, f.status, f.admin_reply, f.created_at"
            + " FROM user_feedback f LEFT JOIN user u ON u.id = f.user_id"
            + (filterStatus ? " WHERE f.status = ?" : "")
            + " ORDER BY CASE WHEN f.status='open' THEN 0 ELSE 1 END, f.id DESC LIMIT 100";
    Object[] args = filterStatus ? new Object[] {st} : new Object[] {};
    return db.query(
        sql,
        (rs, n) -> {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", rs.getLong("id"));
          m.put("user_id", rs.getObject("user_id"));
          m.put("username", rs.getString("username"));
          m.put("email", rs.getString("email"));
          m.put("category", rs.getString("category"));
          m.put("content", rs.getString("content"));
          m.put("images", parseImages(rs.getString("images_json")));
          m.put("contact", rs.getString("contact"));
          m.put("app_version", rs.getString("app_version"));
          m.put("device_info", rs.getString("device_info"));
          m.put("status", rs.getString("status"));
          m.put("admin_reply", rs.getString("admin_reply"));
          Timestamp created = rs.getTimestamp("created_at");
          m.put("created_at", created != null ? created.toInstant().toString() : null);
          return m;
        },
        args);
  }

  @Transactional
  public void adminReply(Long id, String status, String reply) {
    String nextStatus =
        status != null && STATUSES.contains(status.trim().toLowerCase(Locale.ROOT))
            ? status.trim().toLowerCase(Locale.ROOT)
            : "resolved";
    String safeReply = trimMax(reply, 2000);
    int updated =
        db.update(
            "UPDATE user_feedback SET status = ?, admin_reply = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            nextStatus,
            safeReply.isEmpty() ? null : safeReply,
            id);
    if (updated == 0) throw new ApiException(404, "反馈记录不存在");
  }

  private List<String> parseImages(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    try {
      return json.readValue(raw, new TypeReference<List<String>>() {});
    } catch (Exception e) {
      return List.of();
    }
  }

  private void checkRateLimit(String key) {
    long now = Instant.now().toEpochMilli();
    long windowStart = now - 10 * 60_000L;
    Deque<Long> q = rateWindows.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && q.peekFirst() < windowStart) q.pollFirst();
      if (q.size() >= 8) {
        throw new ApiException(429, "提交过于频繁，请稍后再试 / Too many submissions, please try later");
      }
      q.addLast(now);
    }
  }

  private static String trimMax(String s, int max) {
    if (s == null) return "";
    String t = s.trim();
    return t.length() <= max ? t : t.substring(0, max);
  }
}
