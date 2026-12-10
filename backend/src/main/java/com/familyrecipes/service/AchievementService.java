package com.familyrecipes.service;

import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 成就徽章。每枚徽章都由用户真实数据推导：进度来自计数，解锁时间落库，因此可以做到
 * “只提示一次、已读不再弹”。
 */
@Service
public class AchievementService {
  /** 一枚徽章的静态定义。 */
  public record Definition(
      String code,
      String icon,
      String titleZh,
      String titleEn,
      String descZh,
      String descEn,
      int target,
      String metric,
      String color) {}

  public static final List<Definition> DEFINITIONS =
      List.of(
          new Definition("first_recipe", "📖", "开卷有食", "First page", "创建你的第一道菜谱", "Create your first recipe", 1, "recipes", "#F2A93B"),
          new Definition("first_link", "🌊", "海纳百川", "All rivers in", "给菜谱添加一条外部教程链接", "Add an external link to a recipe", 1, "links", "#3D7EA6"),
          new Definition("first_cook", "🔥", "牛刀小试", "First cut", "第一次做菜并留下记录", "Cook a recipe and log it", 1, "cooks", "#D9564A"),
          new Definition("cook_thirty", "👨‍🍳", "炉火纯青", "Forged in fire", "累计做菜 30 次", "Cook 30 times in total", 30, "cooks", "#8E3B34"),
          new Definition("first_friend", "🤝", "高山流水", "Kindred spirit", "和家人或朋友成为好友", "Add your first friend", 1, "friends", "#3F8E7A"),
          new Definition("first_family_group", "🏠", "阖家团圆", "Family reunion", "创建或加入第一个家庭群", "Create or join a family group", 1, "groups", "#2F7D8C"),
          new Definition("first_menu", "🧾", "未雨绸缪", "Plan ahead", "创建第一份点菜或备菜", "Plan your first menu", 1, "menus", "#7A6BC4"),
          new Definition("first_share", "📤", "广而告之", "Spread the word", "把菜谱分享到群里或做成公开链接", "Share a recipe with the family", 1, "shares", "#4C6FBF"),
          new Definition("first_staple", "🧂", "积谷防饥", "Stock the larder", "第一次记录厨房常用品", "Add your first pantry item", 1, "staples", "#B08A3E"),
          new Definition("first_favorite", "⭐", "情有独钟", "One favourite", "收藏第一道喜欢的菜", "Save your first favourite dish", 1, "favorites", "#C9A227"),
          new Definition("first_preference", "🌿", "投其所好", "To each their taste", "第一次记录自己或家人的口味偏好", "Note a taste preference", 1, "preferences", "#5C8F4A"),
          new Definition("first_tag", "🏷️", "口碑载道", "Word of mouth", "收到家人给你的第一个标签", "Receive your first tag", 1, "tags", "#C05C86"));

  @Autowired JdbcTemplate db;

  private int count(String sql, Object... args) {
    Integer n = db.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }

  private Map<String, Integer> metrics(Long user) {
    Map<String, Integer> m = new HashMap<>();
    m.put("recipes", count("SELECT COUNT(*) FROM recipe WHERE creator_id=? AND deleted_at IS NULL", user));
    m.put("cooks", count("SELECT COUNT(*) FROM cooking_history WHERE user_id=?", user));
    m.put("friends", count("SELECT COUNT(*) FROM friendship WHERE (user_id=? OR friend_id=?) AND status='accepted'", user, user));
    m.put("groups", count("SELECT COUNT(*) FROM group_member gm JOIN group_chat g ON g.id=gm.group_id WHERE gm.user_id=? AND g.personal=0", user));
    m.put("menus", count("SELECT COUNT(*) FROM meal_arrangement WHERE owner_id=?", user));
    m.put("shares", count("SELECT (SELECT COUNT(*) FROM recipe_chat_share WHERE shared_by=?)+(SELECT COUNT(*) FROM recipe_share WHERE created_by=?)", user, user));
    m.put("staples", count("SELECT COUNT(*) FROM kitchen_staple WHERE created_by=? AND deleted=0", user));
    m.put("favorites", count("SELECT COUNT(*) FROM user_favorite WHERE user_id=?", user));
    m.put("links", count("SELECT COUNT(*) FROM external_recipe e JOIN recipe r ON r.id=e.recipe_id "
        + "WHERE e.added_by=? AND r.deleted_at IS NULL", user));
    m.put("tags", count("SELECT COUNT(*) FROM user_tag WHERE target_user_id=?", user));
    m.put("preferences", count("SELECT COUNT(*) FROM user_preference WHERE author_id=?", user));
    return m;
  }

  /** 每个请求都重新核对一次进度，新达成的徽章落库；未读的徽章会作为“新解锁”返回。 */
  @Transactional
  public Map<String, Object> overview(Long user) {
    Map<String, Integer> metrics = metrics(user);
    Set<String> unlocked = new HashSet<>(db.queryForList("SELECT code FROM user_achievement WHERE user_id=?", String.class, user));
    List<Map<String, Object>> items = new ArrayList<>();
    List<String> fresh = new ArrayList<>();
    for (Definition d : DEFINITIONS) {
      int value = Math.min(metrics.getOrDefault(d.metric(), 0), d.target);
      boolean nowUnlocked = unlocked.contains(d.code);
      if (!nowUnlocked && value >= d.target) {
        int inserted = db.update("INSERT IGNORE INTO user_achievement(user_id,code) VALUES(?,?)", user, d.code);
        if (inserted == 1) {
          nowUnlocked = true;
          fresh.add(d.code);
          unlocked.add(d.code);
        }
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("code", d.code());
      item.put("icon", d.icon());
      item.put("title", d.titleZh());
      item.put("titleEn", d.titleEn());
      item.put("desc", d.descZh());
      item.put("descEn", d.descEn());
      item.put("target", d.target());
      item.put("progress", value);
      item.put("unlocked", nowUnlocked);
      item.put("color", d.color());
      item.put("unlockedAt", unlockedAt(user, d.code()));
      items.add(item);
    }
    // 已解锁的排前面，其余按进度从高到低
    items.sort((a, b) -> {
      boolean ua = (Boolean) a.get("unlocked"), ub = (Boolean) b.get("unlocked");
      if (ua != ub) return ua ? -1 : 1;
      return Integer.compare((Integer) b.get("progress"), (Integer) a.get("progress"));
    });
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("total", DEFINITIONS.size());
    result.put("unlockedCount", items.stream().filter(i -> (Boolean) i.get("unlocked")).count());
    result.put("items", items);
    // 所有“已解锁但还没看过”的徽章，客户端一次最多弹一个
    Set<String> known = new HashSet<>();
    for (Definition d : DEFINITIONS) known.add(d.code());
    List<String> freshCodes = new ArrayList<>();
    for (String code : db.queryForList(
        "SELECT code FROM user_achievement WHERE user_id=? AND seen=0 ORDER BY unlocked_at", String.class, user)) {
      if (known.contains(code)) freshCodes.add(code);
    }
    result.put("newUnlocks", freshCodes);
    return result;
  }

  private Instant unlockedAt(Long user, String code) {
    var rows = db.queryForList("SELECT unlocked_at FROM user_achievement WHERE user_id=? AND code=?", user, code);
    if (rows.isEmpty()) return null;
    Object value = rows.get(0).get("unlocked_at");
    return value instanceof java.sql.Timestamp t ? t.toInstant() : null;
  }

  /** 用户已经看过这些徽章，之后不再弹出提示。 */
  public void markSeen(Long user, List<String> codes) {
    if (codes == null || codes.isEmpty()) {
      db.update("UPDATE user_achievement SET seen=1 WHERE user_id=? AND seen=0", user);
      return;
    }
    List<String> safe = codes.stream().filter(c -> c != null && c.length() <= 40).toList();
    for (String code : safe) db.update("UPDATE user_achievement SET seen=1 WHERE user_id=? AND code=?", user, code);
  }
}
