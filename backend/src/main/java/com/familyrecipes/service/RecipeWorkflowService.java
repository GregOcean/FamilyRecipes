package com.familyrecipes.service;

import com.familyrecipes.common.*;
import com.familyrecipes.entity.*;
import com.familyrecipes.mapper.RecipeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecipeWorkflowService {
  @Autowired JdbcTemplate db;
  @Autowired RecipeService recipes;
  @Autowired RecipeAccessService access;
  @Autowired KitchenService kitchens;
  @Autowired MediaService media;
  @Autowired ObjectMapper json;
  @Autowired RecipeLikeService likes;
  @Autowired MealService meals;

  private record StockItemLite(Long ingredientId, String name, boolean expiring) {}

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page) {
    return browse(user, kitchen, scope, origin, keyword, taste, minutes, missing, known, seed, page, "");
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine) {
    return browse(user, kitchen, scope, origin, keyword, taste, minutes, missing, known, seed, page, cuisine, "");
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine,
      String sources) {
    return browse(user, kitchen, scope, origin, keyword, taste, minutes, missing, known, seed, page, cuisine, sources, "", "", "", "");
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine,
      String sources,
      String tastes,
      String cuisines,
      String times,
      String stocks) {
    return browse(
        user, kitchen, scope, origin, keyword, taste, minutes, missing, known, seed, page, cuisine, sources, tastes, cuisines, times, stocks, null);
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine,
      String sources,
      String tastes,
      String cuisines,
      String times,
      String stocks,
      Long likedByUserId) {
    return browse(
        user, kitchen, scope, origin, keyword, taste, minutes, missing, known, seed, page, cuisine, sources, tastes, cuisines, times, stocks, likedByUserId, "", false);
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine,
      String sources,
      String tastes,
      String cuisines,
      String times,
      String stocks,
      Long likedByUserId,
      String scene,
      boolean english) {
    return browse(
        user,
        kitchen,
        scope,
        origin,
        keyword,
        taste,
        minutes,
        missing,
        known,
        seed,
        page,
        cuisine,
        sources,
        tastes,
        cuisines,
        times,
        stocks,
        likedByUserId,
        "",
        "any",
        scene,
        english);
  }

  public PageResult<Recipe> browse(
      Long user,
      Long kitchen,
      String scope,
      String origin,
      String keyword,
      String taste,
      Integer minutes,
      Integer missing,
      boolean known,
      String seed,
      int page,
      String cuisine,
      String sources,
      String tastes,
      String cuisines,
      String times,
      String stocks,
      Long likedByUserId,
      String likedByUserIds,
      String likeMatchMode,
      String scene,
      boolean english) {
    boolean tagOnly = keyword != null && keyword.trim().startsWith("#");
    if (tagOnly) keyword = keyword.trim().substring(1).trim();
    if (keyword == null) keyword = "";
    String safeScene = scene == null ? "" : scene.trim();
    if (!Set.of("", "fridge", "quick", "nostalgia").contains(safeScene)) {
      throw new ApiException(400, "场景参数不合法");
    }
    String safeLikeMode =
        (likeMatchMode == null || likeMatchMode.isBlank())
            ? "any"
            : likeMatchMode.trim().toLowerCase(Locale.ROOT);
    if (!Set.of("any", "all").contains(safeLikeMode)) {
      throw new ApiException(400, "喜好筛选模式不合法");
    }
    Set<Long> likedUsers = new LinkedHashSet<>();
    if (likedByUserId != null) likedUsers.add(likedByUserId);
    if (likedByUserIds != null && !likedByUserIds.isBlank()) {
      for (String token : likedByUserIds.split(",")) {
        String t = token.trim();
        if (t.isEmpty()) continue;
        try {
          long uid = Long.parseLong(t);
          if (uid <= 0) throw new ApiException(400, "成员筛选参数不合法");
          likedUsers.add(uid);
        } catch (NumberFormatException e) {
          throw new ApiException(400, "成员筛选参数不合法");
        }
        if (likedUsers.size() > 30) throw new ApiException(400, "最多同时选择 30 位家人");
      }
    }

    var tasteValues = selections(tastes, 12, 20);
    var cuisineValues = selections(cuisines, 100, 50);
    var timeValues = selections(times, 4, 3);
    var stockValues = selections(stocks, 2, 2);
    if (!Set.of("15", "30", "60", "-60").containsAll(timeValues) || !Set.of("0", "-1").containsAll(stockValues))
      throw new ApiException(400, "筛选参数不合法");
    var selectedSources = new LinkedHashSet<String>();
    if (sources == null || sources.length() > 80) throw new ApiException(400, "来源筛选不合法");
    if (!sources.isBlank()) {
      selectedSources.addAll(Arrays.asList(sources.split(",", -1)));
      if (!Set.of("created", "known", "favorites", "shared").containsAll(selectedSources))
        throw new ApiException(400, "来源筛选不合法");
      if (user == null) throw new ApiException(401, "请先登录");
    }
    if (cuisine == null || cuisine.length() > 50) throw new ApiException(400, "菜系不合法");
    if (page < 1
        || page > 10000
        || !Set.of("discovery", "mine").contains(scope)
        || !Set.of("all", "created", "favorites", "shared").contains(origin)
        || keyword.length() > 100
        || taste.length() > 20
        || seed.length() > 64
        || minutes != null && minutes < 1 && minutes != -60
        || missing != null && missing < -1) throw new ApiException(400, "筛选参数不合法");
    if (kitchen != null) {
      if ("mine".equals(scope) && missing == null && stockValues.isEmpty() && !"fridge".equals(safeScene) && likedUsers.isEmpty()) {
        // 个人维度统计/收藏列表不强依赖厨房：若本地残留了已退群的旧 kitchenId，优雅降级为 null 避免整页报错
        try {
          kitchens.requireMember(kitchen, user);
        } catch (Exception ignored) {
          kitchen = null;
        }
      } else {
        kitchens.requireMember(kitchen, user);
      }
    }
    if (kitchen == null && user != null && ("fridge".equals(safeScene) || !likedUsers.isEmpty())) {
      var myKitchens = kitchens.list(user);
      if (!myKitchens.isEmpty()) kitchen = myKitchens.get(0).getId();
    }
    for (Long uid : likedUsers) {
      likes.validateLikedBy(kitchen, uid, user);
    }
    if ((missing != null || !stockValues.isEmpty() || "fridge".equals(safeScene)) && kitchen == null)
      throw new ApiException(400, "请先登录并选择厨房");
    if ("nostalgia".equals(safeScene) && user == null) throw new ApiException(401, "请先登录");

    // 预读当前厨房的非底料生鲜库存与冰箱公告板关键词（轻量级内存列表，零额外慢子查询）
    List<StockItemLite> freshStock = loadFreshKitchenStock(kitchen);
    List<String> memoWords = loadKitchenMemoKeywords(kitchen);

    List<Object> args = new ArrayList<>();
    String where = " WHERE " + RecipeMapper.VISIBLE.replace("#{viewerId}", "?");
    for (int i = 0; i < RecipeMapper.VISIBLE.split("#\\{viewerId\\}", -1).length - 1; i++) args.add(user);

    if (likedUsers.size() == 1) {
      where += " AND EXISTS(SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id=?)";
      args.add(likedUsers.iterator().next());
    } else if (likedUsers.size() > 1 && "all".equals(safeLikeMode)) {
      // 交集（共同爱吃）：每位所选成员都必须标过喜欢
      for (Long uid : likedUsers) {
        where += " AND EXISTS(SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id=?)";
        args.add(uid);
      }
    } else if (likedUsers.size() > 1) {
      // 并集（任一爱吃）：满足任意一位所选成员喜欢即可
      where +=
          " AND EXISTS(SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id IN ("
              + String.join(",", Collections.nCopies(likedUsers.size(), "?"))
              + "))";
      args.addAll(likedUsers);
    }

    // 预查同家庭群（非私人群）的其他成员 ID，用简单的 IN 列表替代多层 OR 嵌套的 3 表关联子查询，兼顾 MySQL 8.0 兼容性与毫秒级性能
    List<Long> familyPeerIds =
        user == null
            ? List.of()
            : db.queryForList(
                "SELECT DISTINCT gm2.user_id FROM group_member gm1"
                    + " JOIN group_member gm2 ON gm2.group_id = gm1.group_id"
                    + " JOIN group_chat fgc ON fgc.id = gm1.group_id"
                    + " WHERE COALESCE(fgc.personal, 0) = 0 AND gm1.user_id = ? AND gm2.user_id <> ?",
                Long.class,
                user,
                user);

    String familyCreatorClause =
        familyPeerIds.isEmpty()
            ? "1=0"
            : "r.creator_id IN (" + String.join(",", Collections.nCopies(familyPeerIds.size(), "?")) + ")";
    String sharedPredicate =
        "((r.visibility='group' OR "
            + familyCreatorClause
            + " OR "
            + ("(" + RecipeMapper.MEAL_SHARED + " OR " + RecipeMapper.CHAT_SHARED + " OR " + RecipeMapper.USER_SHARED + ")").replace("#{viewerId}", "?")
            + ") AND r.creator_id<>?)";

    if (!selectedSources.isEmpty()) {
      var predicates = new ArrayList<String>();
      for (String source : selectedSources) {
        switch (source) {
          case "created" -> {
            predicates.add("r.creator_id=?");
            args.add(user);
          }
          case "known" -> {
            predicates.add("EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r.id AND c.user_id=?)");
            args.add(user);
          }
          case "favorites" -> {
            predicates.add("EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r.id AND f.user_id=?)");
            args.add(user);
          }
          case "shared" -> {
            predicates.add(sharedPredicate);
            args.addAll(familyPeerIds);
            Collections.addAll(args, user, user, user, user);
          }
          default -> throw new ApiException(400, "来源筛选不合法");
        }
      }
      where += " AND (" + String.join(" OR ", predicates) + ")";
    } else {
      // 兼容旧版客户端 scope=mine 与 origin/known 组合：有明确单项过滤（created / favorites / shared / known）时直走单项索引，不再叠加冗余大 OR
      boolean appliedSpecificOrigin = false;
      if (origin.equals("created")) {
        where += " AND r.creator_id=?";
        args.add(user);
        appliedSpecificOrigin = true;
      } else if (origin.equals("favorites")) {
        where += " AND EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r.id AND f.user_id=?)";
        args.add(user);
        appliedSpecificOrigin = true;
      } else if (origin.equals("shared")) {
        where += " AND " + sharedPredicate;
        args.addAll(familyPeerIds);
        Collections.addAll(args, user, user, user, user);
        appliedSpecificOrigin = true;
      }
      if (known) {
        where += " AND EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r.id AND c.user_id=?)";
        args.add(user);
        appliedSpecificOrigin = true;
      }
      if (!appliedSpecificOrigin && scope.equals("mine")) {
        if (user == null) {
          return new PageResult<>(List.of(), 0L, page, 20);
        }
        String mine =
            "(r.creator_id=? OR EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r.id AND"
                + " f.user_id=?) OR EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r.id AND"
                + " c.user_id=?) OR "
                + sharedPredicate
                + ")";
        where += " AND " + mine;
        Collections.addAll(args, user, user, user);
        args.addAll(familyPeerIds);
        Collections.addAll(args, user, user, user, user);
      }
    }

    if (tagOnly && !keyword.isBlank()) {
      where += " AND EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_value LIKE ?)";
      args.add("%" + keyword + "%");
    } else if (!keyword.isBlank()) {
      where +=
          " AND (r.name LIKE ? OR r.description LIKE ? OR EXISTS(SELECT 1 FROM recipe_tag t WHERE"
              + " t.recipe_id=r.id AND t.tag_value LIKE ?) OR EXISTS(SELECT 1 FROM"
              + " recipe_ingredient ri JOIN ingredient i ON i.id=ri.ingredient_id WHERE"
              + " ri.recipe_id=r.id AND i.name LIKE ?) OR EXISTS(SELECT 1 FROM content_translations ct "
              + "WHERE ct.source_hash=SHA2(r.name,256) AND ct.kind='content' AND ct.status='ready' AND ct.translated_text LIKE ?) OR EXISTS(SELECT 1 FROM content_translations ct "
              + "WHERE ct.source_hash=SHA2(r.description,256) AND ct.kind='content' AND ct.status='ready' AND ct.translated_text LIKE ?))";
      for (int i = 0; i < 6; i++) args.add("%" + keyword + "%");
    }

    if (!tasteValues.isEmpty()) {
      where +=
          " AND EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_type='taste' AND ("
              + String.join(" OR ", Collections.nCopies(tasteValues.size(), "t.tag_value LIKE ?"))
              + "))";
      for (String value : tasteValues) args.add("%" + value + "%");
    } else if (!taste.isBlank()) {
      for (String part : taste.equals("酸辣") ? List.of("酸", "辣") : List.of(taste)) {
        where += " AND EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_type='taste' AND t.tag_value LIKE ?)";
        args.add("%" + part + "%");
      }
    }

    if (!timeValues.isEmpty()) {
      var durations = new ArrayList<String>();
      for (String value : timeValues) {
        int limit = Integer.parseInt(value);
        durations.add(limit < 0 ? "r.cooking_time>?" : "(r.cooking_time IS NULL OR r.cooking_time<=?)");
        args.add(Math.abs(limit));
      }
      where += " AND (" + String.join(" OR ", durations) + ")";
    } else if (minutes != null) {
      where += minutes == -60 ? " AND r.cooking_time>?" : " AND (r.cooking_time IS NULL OR r.cooking_time<=?)";
      args.add(minutes == -60 ? 60 : minutes);
    }

    if (!cuisineValues.isEmpty() || !cuisine.isBlank()) {
      Set<String> values = new LinkedHashSet<>();
      for (String selected : cuisineValues.isEmpty() ? List.of(cuisine) : cuisineValues)
        values.addAll(CuisineCatalog.expand(selected));
      where +=
          " AND EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_type='cuisine' AND t.tag_value IN ("
              + String.join(",", Collections.nCopies(values.size(), "?"))
              + "))";
      args.addAll(values);
    }

    // ---------- 智能场景过滤（不苛求用户录全油盐葱姜或耗时 Tag） ----------
    if ("fridge".equals(safeScene)) {
      if (freshStock.isEmpty()) {
        return new PageResult<>(List.of(), 0L, page, 20);
      }
      List<String> stockConds = new ArrayList<>();
      List<Long> stockIds = freshStock.stream().map(StockItemLite::ingredientId).filter(Objects::nonNull).distinct().toList();
      if (!stockIds.isEmpty()) {
        stockConds.add(
            "EXISTS(SELECT 1 FROM recipe_ingredient ri WHERE ri.recipe_id=r.id AND ri.ingredient_id IN ("
                + String.join(",", Collections.nCopies(stockIds.size(), "?"))
                + "))");
        args.addAll(stockIds);
      }
      for (StockItemLite st : freshStock.stream().limit(8).toList()) {
        if (st.name() != null && st.name().length() >= 2) {
          stockConds.add("r.name LIKE ?");
          args.add("%" + st.name() + "%");
        }
      }
      if (!stockConds.isEmpty()) {
        where += " AND (" + String.join(" OR ", stockConds) + ")";
      }
    } else if ("quick".equals(safeScene)) {
      // 快手家常：包含明确耗时 <=30 分钟的菜，以及用户未填耗时但非慢炖的家常菜（不再误杀用户手建菜谱！）
      where +=
          " AND (r.cooking_time IS NULL OR (r.cooking_time > 0 AND r.cooking_time <= 30))"
              + " AND r.name NOT LIKE '%慢炖%' AND r.name NOT LIKE '%佛跳墙%'";
    } else if ("nostalgia".equals(safeScene)) {
      // 久未翻牌：家人标过爱吃、自己收藏过或标过会做，且最近 14 天内没做过的拿手菜
      where +=
          " AND (EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r.id AND f.user_id=?)"
              + " OR EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r.id AND c.user_id=?)"
              + " OR EXISTS(SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id=?))"
              + " AND NOT EXISTS(SELECT 1 FROM cooking_history h WHERE h.recipe_id=r.id AND h.user_id=? AND h.cooked_at > DATE_SUB(NOW(), INTERVAL 14 DAY))";
      Collections.addAll(args, user, user, user, user);
    }

    Integer stockConstraint = missing;
    if (!stockValues.isEmpty()) stockConstraint = stockValues.contains("-1") ? -1 : 0;
    if (stockConstraint != null && stockConstraint == -1) {
      where +=
          " AND EXISTS(SELECT 1 FROM recipe_ingredient ri JOIN fridge_item f ON f.ingredient_id=ri.ingredient_id WHERE ri.recipe_id=r.id AND f.kitchen_id=? AND f.status IN ('normal','expiring') AND (f.expiry_date IS NULL OR f.expiry_date>=CURRENT_DATE))";
      args.add(kitchen);
    } else if (stockConstraint != null) {
      where +=
          " AND EXISTS(SELECT 1 FROM recipe_ingredient ri WHERE ri.recipe_id=r.id) AND (SELECT"
              + " COUNT(DISTINCT ri.ingredient_id) FROM recipe_ingredient ri JOIN ingredient ing ON ing.id=ri.ingredient_id WHERE"
              + " ri.recipe_id=r.id AND ing.name NOT IN ('盐','糖','油','食用油','生抽','老抽','酱油','蚝油','醋','料酒','淀粉','葱','小葱','姜','生姜','蒜','大蒜','水','清水')"
              + " AND NOT EXISTS(SELECT 1 FROM fridge_item f WHERE"
              + " f.ingredient_id=ri.ingredient_id AND f.kitchen_id=? AND f.status IN"
              + " ('normal','expiring') AND (f.expiry_date IS NULL OR f.expiry_date>=CURRENT_DATE)))<=?";
      args.add(kitchen);
      args.add(stockConstraint);
    }

    Long total = db.queryForObject("SELECT COUNT(*) FROM recipe r" + where, Long.class, args.toArray());

    String order = " ORDER BY r.id DESC";
    if (tagOnly && !keyword.isBlank()) {
      order =
          " ORDER BY CASE WHEN EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_value=?) THEN 0 ELSE 1 END,"
              + " COALESCE(r.view_count,0) DESC, COALESCE(r.favorite_count,0) DESC,r.id DESC";
      args.add(keyword);
    } else if (!keyword.isBlank()) {
      order =
          " ORDER BY CASE WHEN r.name=? OR EXISTS(SELECT 1 FROM content_translations ct WHERE ct.source_hash=SHA2(r.name,256) AND ct.kind='content' AND ct.status='ready' AND ct.translated_text=?) THEN 0 "
              + "WHEN r.name LIKE ? OR EXISTS(SELECT 1 FROM content_translations ct WHERE ct.source_hash=SHA2(r.name,256) AND ct.kind='content' AND ct.status='ready' AND ct.translated_text LIKE ?) THEN 1 "
              + "WHEN EXISTS(SELECT 1 FROM recipe_ingredient ri JOIN ingredient i ON i.id=ri.ingredient_id WHERE ri.recipe_id=r.id AND i.name LIKE ?) THEN 2 ELSE 3 END,"
              + " COALESCE(r.view_count,0) DESC, COALESCE(r.favorite_count,0) DESC,r.id DESC";
      Collections.addAll(args, keyword, keyword, "%" + keyword + "%", "%" + keyword + "%", "%" + keyword + "%");
    } else if ("fridge".equals(safeScene)) {
      // 冰箱有材场景：临期生鲜优先 -> 命中生鲜种类越多越靠前
      List<Long> expIds = freshStock.stream().filter(StockItemLite::expiring).map(StockItemLite::ingredientId).filter(Objects::nonNull).distinct().toList();
      List<Long> allStockIds = freshStock.stream().map(StockItemLite::ingredientId).filter(Objects::nonNull).distinct().toList();
      StringBuilder sc = new StringBuilder("(");
      sc.append("MOD(CRC32(CONCAT(r.id,':',?)),100)/60.0");
      args.add(seed);
      if (!expIds.isEmpty()) {
        sc.append(" + 10*(SELECT COUNT(*) FROM recipe_ingredient ri WHERE ri.recipe_id=r.id AND ri.ingredient_id IN (")
            .append(String.join(",", Collections.nCopies(expIds.size(), "?")))
            .append("))");
        args.addAll(expIds);
      }
      if (!allStockIds.isEmpty()) {
        sc.append(" + 4*(SELECT COUNT(*) FROM recipe_ingredient ri WHERE ri.recipe_id=r.id AND ri.ingredient_id IN (")
            .append(String.join(",", Collections.nCopies(allStockIds.size(), "?")))
            .append("))");
        args.addAll(allStockIds);
      }
      sc.append(")");
      order = " ORDER BY " + sc + " DESC, r.id DESC";
    } else if ("quick".equals(safeScene)) {
      order =
          " ORDER BY (CASE WHEN r.cooking_time IS NOT NULL AND r.cooking_time<=20 THEN 5"
              + " WHEN EXISTS(SELECT 1 FROM recipe_tag t WHERE t.recipe_id=r.id AND t.tag_value='快手') THEN 4"
              + " WHEN r.creator_id=? THEN 3 ELSE 1 END + MOD(CRC32(CONCAT(r.id,':',?)),100)/40.0) DESC, r.id DESC";
      args.add(user == null ? -1L : user);
      args.add(seed);
    } else if ("nostalgia".equals(safeScene)) {
      order =
          " ORDER BY COALESCE((SELECT MAX(h.cooked_at) FROM cooking_history h WHERE h.recipe_id=r.id AND h.user_id=?), '2000-01-01') ASC,"
              + " MOD(CRC32(CONCAT(r.id,':',?)),100) DESC";
      args.add(user);
      args.add(seed);
    } else if (scope.equals("discovery")) {
      order = buildSmartDiscoveryOrder(user, seed, freshStock, memoWords, likedUsers, safeLikeMode, familyPeerIds, args);
    }

    args.add((page - 1) * 20);
    var ids =
        db.queryForList(
            "SELECT r.id FROM recipe r" + where + order + " LIMIT 20 OFFSET ?",
            Long.class,
            args.toArray());
    return new PageResult<>(browseCards(ids, user, kitchen, freshStock, memoWords, english), total, page, 20);
  }

  /**
   * 综合零录入智能推荐排序：
   * - 临期与冰箱现有生鲜主料加分 + 公告板意图词加分 + 家人爱吃加分 + 久未做唤醒 + 当前饭点上下文
   * - 近 3 天刚做过的菜自动降权去重（避免天天刷到刚吃过的同一道老菜）+ 明确忌口食材自动降权
   */
  private String buildSmartDiscoveryOrder(
      Long user,
      String seed,
      List<StockItemLite> freshStock,
      List<String> memoWords,
      Set<Long> likedUsers,
      String safeLikeMode,
      List<Long> familyPeerIds,
      List<Object> args) {
    if (user == null) {
      args.add(seed);
      return " ORDER BY MOD(CRC32(CONCAT(r.id,':',?)),100)/50.0 DESC, r.id DESC";
    }
    StringBuilder score = new StringBuilder("(MOD(CRC32(CONCAT(r.id,':',?)),100)/25.0");
    args.add(seed);

    // 多人并集筛选时，被更多位所选成员同时爱吃的菜自然优先排在前面
    if (likedUsers != null && likedUsers.size() > 1 && "any".equals(safeLikeMode)) {
      score.append(" + 3.0*(SELECT COUNT(*) FROM user_recipe_like lm WHERE lm.recipe_id=r.id AND lm.user_id IN (")
          .append(String.join(",", Collections.nCopies(likedUsers.size(), "?")))
          .append("))");
      args.addAll(likedUsers);
    }

    // 1. 自家厨房与同群家人手建私房菜 + 本人/家人爱吃优先置顶，避免被数千道公共库菜谱淹没
    if (familyPeerIds != null && !familyPeerIds.isEmpty()) {
      String ph = String.join(",", Collections.nCopies(familyPeerIds.size(), "?"));
      score.append(" + 5.5*(r.creator_id=? OR r.visibility='group' OR r.creator_id IN (").append(ph).append("))");
      args.add(user);
      args.addAll(familyPeerIds);
    } else {
      score.append(" + 5.5*(r.creator_id=? OR r.visibility='group')");
      args.add(user);
    }
    score.append(" + 6.5*EXISTS(SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id=?)");
    args.add(user);
    if (familyPeerIds != null && !familyPeerIds.isEmpty()) {
      String ph = String.join(",", Collections.nCopies(familyPeerIds.size(), "?"));
      score.append(" + 3.8*EXISTS(SELECT 1 FROM user_recipe_like fl WHERE fl.recipe_id=r.id AND fl.user_id IN (").append(ph).append("))");
      args.addAll(familyPeerIds);
    }
    score.append(" + 2.8*EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r.id AND f.user_id=?)");
    args.add(user);
    score.append(" + 2.2*EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r.id AND c.user_id=?)");
    args.add(user);

    // 2. 近 3 天刚做过的菜显著降权休息（防刷屏疲劳），超过 20 天未做的收藏/会做菜唤醒加权
    score.append(" - 7.5*EXISTS(SELECT 1 FROM cooking_history h WHERE h.recipe_id=r.id AND h.user_id=? AND h.cooked_at > DATE_SUB(NOW(), INTERVAL 3 DAY))");
    args.add(user);
    score.append(" + 2.5*(EXISTS(SELECT 1 FROM user_favorite f2 WHERE f2.recipe_id=r.id AND f2.user_id=?) AND NOT EXISTS(SELECT 1 FROM cooking_history h2 WHERE h2.recipe_id=r.id AND h2.user_id=? AND h2.cooked_at > DATE_SUB(NOW(), INTERVAL 20 DAY)))");
    args.add(user);
    args.add(user);

    // 3. 冰箱现有生鲜主料（尤其临期食材！）柔性加权
    List<Long> expIds = freshStock.stream().filter(StockItemLite::expiring).map(StockItemLite::ingredientId).filter(Objects::nonNull).distinct().toList();
    List<Long> normalIds = freshStock.stream().filter(s -> !s.expiring()).map(StockItemLite::ingredientId).filter(Objects::nonNull).distinct().toList();
    if (!expIds.isEmpty()) {
      score.append(" + 5.5*EXISTS(SELECT 1 FROM recipe_ingredient ri WHERE ri.recipe_id=r.id AND ri.ingredient_id IN (")
          .append(String.join(",", Collections.nCopies(expIds.size(), "?")))
          .append("))");
      args.addAll(expIds);
    }
    if (!normalIds.isEmpty()) {
      score.append(" + 3.0*EXISTS(SELECT 1 FROM recipe_ingredient ri WHERE ri.recipe_id=r.id AND ri.ingredient_id IN (")
          .append(String.join(",", Collections.nCopies(normalIds.size(), "?")))
          .append("))");
      args.addAll(normalIds);
    }

    // 4. 冰箱手写公告板提到的食材彩蛋提权（如“记得泡香菇”）
    for (String mw : memoWords) {
      score.append(" + 4.5*(r.name LIKE ?)");
      args.add("%" + mw + "%");
    }

    // 5. 早晨饭点自动提权早餐粥面蛋类
    int hour = LocalDateTime.now().getHour();
    if (hour >= 5 && hour < 10) {
      score.append(" + 3.0*(r.name LIKE '%粥%' OR r.name LIKE '%蛋%' OR r.name LIKE '%面%' OR EXISTS(SELECT 1 FROM recipe_tag tm WHERE tm.recipe_id=r.id AND tm.tag_value='早餐'))");
    }

    // 6. 明确不喜/忌口降权
    score.append(" - 5.0*EXISTS(SELECT 1 FROM user_dislike d WHERE d.user_id=? AND d.recipe_id=r.id)");
    args.add(user);
    score.append(
        " - 5.0*EXISTS(SELECT 1 FROM user_preference up JOIN recipe_ingredient ri2 ON ri2.ingredient_id=up.ingredient_id"
            + " WHERE up.user_id=? AND up.kind='AVOID' AND up.ingredient_id IS NOT NULL AND ri2.recipe_id=r.id)");
    args.add(user);

    score.append(")");
    return " ORDER BY " + score + " DESC, r.id DESC";
  }

  /** 点开搜索框时的智能一键搜词：冰箱临期/现有生鲜 + 公告板提及食材 + 饭点灵感。 */
  public List<Map<String, String>> searchHints(Long user, Long kitchen, boolean english) {
    if (user == null) {
      kitchen = null;
    } else if (kitchen != null) {
      try {
        kitchens.requireMember(kitchen, user);
      } catch (Exception ignored) {
        kitchen = null;
      }
    }
    List<Map<String, String>> out = new ArrayList<>();
    Set<String> seenQueries = new HashSet<>();

    if (kitchen != null) {
      for (StockItemLite st : loadFreshKitchenStock(kitchen)) {
        if (st.name() == null || st.name().isBlank()) continue;
        String q = st.name().trim();
        if (seenQueries.add(q)) {
          String prefix = st.expiring() ? "⏰ " : "🧊 ";
          out.add(RecipeSmartHelper.chip(prefix + q, q));
          if (out.size() >= 4) break;
        }
      }
      for (String mw : loadKitchenMemoKeywords(kitchen)) {
        if (seenQueries.add(mw)) {
          out.add(RecipeSmartHelper.chip("📌 " + mw, mw));
        }
      }
    }

    for (Map<String, String> tChip : RecipeSmartHelper.timeInspirationChips(LocalDateTime.now(), english)) {
      if (seenQueries.add(tChip.get("query"))) {
        out.add(tChip);
      }
      if (out.size() >= 8) break;
    }
    return out;
  }

  /**
   * 新建菜谱时的菜名去重与复用候选查询：
   * 返回本人已创建（mine）、同群家人创建（family）、以及公开菜谱库（public）中的同名/近义菜谱，最多 5 条。
   */
  public List<Map<String, Object>> findSimilarForEditor(Long user, String rawName, Long excludeId) {
    if (user == null || rawName == null) return List.of();
    String cleaned = rawName.trim().replaceAll("[\\s·•・()（）【】\\[\\]]+", "");
    if (cleaned.length() < 2 || cleaned.length() > 80) return List.of();

    String core =
        cleaned.replaceFirst("^(家常|私房|秘制|快手|简易|正宗|懒人|妈妈的|外婆的|奶奶的|爸爸的)+", "");
    if (core.length() < 2) core = cleaned;
    String alt =
        core.replace("西红柿", "番茄")
            .replace("马铃薯", "土豆")
            .replace("炒鸡蛋", "炒蛋");
    String alt2 =
        core.replace("番茄", "西红柿")
            .replace("土豆", "马铃薯")
            .replace("炒蛋", "炒鸡蛋");

    Set<String> terms = new LinkedHashSet<>();
    terms.add(cleaned);
    terms.add(core);
    if (alt.length() >= 2) terms.add(alt);
    if (alt2.length() >= 2) terms.add(alt2);

    List<Object> args = new ArrayList<>();
    StringBuilder sql =
        new StringBuilder(
            "SELECT r.id, r.name, r.cover_image, r.creator_id, r.visibility, r.cooking_time,"
                + " u.username AS creator_name,"
                + " (SELECT COUNT(*) FROM cooking_step cs WHERE cs.recipe_id = r.id) AS step_count,"
                + " EXISTS(SELECT 1 FROM group_member gm1 JOIN group_member gm2 ON gm2.group_id = gm1.group_id"
                + "   JOIN group_chat gc ON gc.id = gm1.group_id"
                + "   WHERE COALESCE(gc.personal, 0) = 0 AND gm1.user_id = ? AND gm2.user_id = r.creator_id) AS same_family"
                + " FROM recipe r LEFT JOIN user u ON u.id = r.creator_id"
                + " WHERE ");
    args.add(user);

    sql.append(RecipeMapper.VISIBLE.replace("#{viewerId}", "?"));
    for (int i = 0; i < RecipeMapper.VISIBLE.split("#\\{viewerId\\}", -1).length - 1; i++) {
      args.add(user);
    }
    if (excludeId != null && excludeId > 0) {
      sql.append(" AND r.id <> ?");
      args.add(excludeId);
    }

    List<String> namePreds = new ArrayList<>();
    for (String term : terms) {
      namePreds.add("r.name LIKE ?");
      args.add("%" + term + "%");
      namePreds.add("(CHAR_LENGTH(r.name) >= 2 AND ? LIKE CONCAT('%', r.name, '%'))");
      args.add(term);
    }
    sql.append(" AND (").append(String.join(" OR ", namePreds)).append(")");

    // 排序优先级：1. 本人已建 > 家人已建 > 公开库；2. 完全同名/核心词同名优先；3. 步骤更完整的优先
    sql.append(" ORDER BY CASE WHEN r.creator_id = ? THEN 0 WHEN r.visibility = 'group' THEN 1 ELSE 2 END ASC,");
    args.add(user);
    sql.append(" CASE WHEN r.name = ? OR r.name = ? THEN 0 ELSE 1 END ASC,");
    args.add(cleaned);
    args.add(core);
    sql.append(" step_count DESC, r.id DESC LIMIT 6");

    List<Map<String, Object>> candidates =
        db.query(
            sql.toString(),
            (rs, n) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              long id = rs.getLong("id");
              Long creatorId = (Long) rs.getObject("creator_id");
              String vis = rs.getString("visibility");
              boolean sameFamily = rs.getBoolean("same_family");
              String relation =
                  Objects.equals(creatorId, user)
                      ? "mine"
                      : ("group".equals(vis) || sameFamily ? "family" : "public");
              m.put("id", id);
              m.put("name", rs.getString("name"));
              m.put("cover_image", rs.getString("cover_image"));
              m.put("relation", relation);
              m.put("creator_name", rs.getString("creator_name"));
              m.put("cooking_time", rs.getObject("cooking_time"));
              m.put("step_count", rs.getInt("step_count"));
              return m;
            },
            args.toArray());

    if (candidates.isEmpty()) return List.of();

    // 批量补齐前 4 项食材预览，方便用户一眼判断做法是不是自己想要的那版
    List<Long> ids = candidates.stream().map(m -> (Long) m.get("id")).toList();
    String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
    Map<Long, List<String>> ingByRecipe = new HashMap<>();
    db.query(
        "SELECT ri.recipe_id, i.name FROM recipe_ingredient ri JOIN ingredient i ON i.id = ri.ingredient_id"
            + " WHERE ri.recipe_id IN ("
            + ph
            + ") ORDER BY ri.is_main DESC, ri.id ASC",
        rs -> {
          long rid = rs.getLong("recipe_id");
          String nm = rs.getString("name");
          if (nm != null && !nm.isBlank()) {
            List<String> list = ingByRecipe.computeIfAbsent(rid, k -> new ArrayList<>());
            if (list.size() < 4 && !list.contains(nm)) list.add(nm);
          }
        },
        ids.toArray());

    for (Map<String, Object> item : candidates) {
      List<String> ings = ingByRecipe.getOrDefault((Long) item.get("id"), List.of());
      item.put("ingredient_preview", ings.isEmpty() ? null : String.join(" · ", ings));
    }
    return candidates.size() > 5 ? candidates.subList(0, 5) : candidates;
  }

  private List<StockItemLite> loadFreshKitchenStock(Long kitchen) {
    if (kitchen == null) return List.of();
    return db.query(
        "SELECT f.ingredient_id, COALESCE(NULLIF(TRIM(i.name),''), '') AS ing_name, f.status, f.expiry_date"
            + " FROM fridge_item f LEFT JOIN ingredient i ON i.id = f.ingredient_id"
            + " WHERE f.kitchen_id = ? AND f.status IN ('normal', 'expiring')"
            + " AND (f.expiry_date IS NULL OR f.expiry_date >= CURRENT_DATE)"
            + " ORDER BY CASE WHEN f.status='expiring' THEN 0 ELSE 1 END, COALESCE(f.expiry_date, '2099-12-31') ASC LIMIT 30",
        (rs, n) -> {
          String nm = rs.getString("ing_name");
          boolean exp = "expiring".equals(rs.getString("status"));
          return new StockItemLite((Long) rs.getObject("ingredient_id"), nm, exp);
        },
        kitchen)
        .stream()
        .filter(s -> !RecipeSmartHelper.isPantryStaple(s.name()))
        .toList();
  }

  private List<String> loadKitchenMemoKeywords(Long kitchen) {
    if (kitchen == null) return List.of();
    try {
      var list = db.queryForList("SELECT content FROM kitchen_memo WHERE kitchen_id = ?", String.class, kitchen);
      if (list.isEmpty()) return List.of();
      return RecipeSmartHelper.extractMemoFoodKeywords(list.get(0));
    } catch (Exception e) {
      return List.of();
    }
  }

  /** 为列表卡片高效批量组装标签、主料预览以及一句话温情推荐理由（recommendReason）。 */
  private List<Recipe> browseCards(
      List<Long> ids,
      Long user,
      Long kitchen,
      List<StockItemLite> freshStock,
      List<String> memoWords,
      boolean english) {
    if (ids.isEmpty()) return List.of();
    String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
    var rows =
        db.query(
            "SELECT r.id,r.name,r.cover_image,r.cooking_time,r.difficulty,r.servings,r.creator_id,r.visibility,"
                + "r.favorite_count,r.like_count,r.dislike_count,r.view_count,"
                + "NULLIF(LEFT(TRIM(REPLACE(REPLACE(COALESCE(r.description,''), '\\r', ' '), '\\n', ' ')), 120), '') AS summary_text "
                + "FROM recipe r WHERE r.id IN ("
                + placeholders
                + ")",
            org.springframework.jdbc.core.BeanPropertyRowMapper.newInstance(Recipe.class),
            ids.toArray());
    var tags =
        db.query(
            "SELECT * FROM recipe_tag WHERE recipe_id IN (" + placeholders + ") ORDER BY id",
            org.springframework.jdbc.core.BeanPropertyRowMapper.newInstance(RecipeTag.class),
            ids.toArray());

    Map<Long, List<String>> recipeIngNames = new HashMap<>();
    Map<Long, Set<Long>> recipeIngIds = new HashMap<>();
    db.query(
        "SELECT ri.recipe_id, ri.ingredient_id, i.name"
            + " FROM recipe_ingredient ri JOIN ingredient i ON i.id=ri.ingredient_id"
            + " WHERE ri.recipe_id IN ("
            + placeholders
            + ") ORDER BY COALESCE(ri.is_main,0) DESC, ri.id ASC",
        rs -> {
          long rid = rs.getLong("recipe_id");
          Long iid = (Long) rs.getObject("ingredient_id");
          String nm = rs.getString("name");
          if (iid != null) recipeIngIds.computeIfAbsent(rid, k -> new HashSet<>()).add(iid);
          if (nm != null && !nm.isBlank()) recipeIngNames.computeIfAbsent(rid, k -> new ArrayList<>()).add(nm);
        },
        ids.toArray());

    Set<Long> favorites = new HashSet<>();
    Set<Long> longNoCook = new HashSet<>();
    Map<Long, String> familyLoverByRecipe = new HashMap<>();

    if (user != null) {
      var uArgs = new ArrayList<Object>();
      uArgs.add(user);
      uArgs.addAll(ids);
      favorites.addAll(
          db.queryForList(
              "SELECT recipe_id FROM user_favorite WHERE user_id=? AND recipe_id IN (" + placeholders + ")",
              Long.class,
              uArgs.toArray()));

      // 收藏或会做、且最近 21 天未做过的拿手菜
      var ncArgs = new ArrayList<Object>();
      ncArgs.add(user);
      ncArgs.add(user);
      ncArgs.add(user);
      ncArgs.addAll(ids);
      longNoCook.addAll(
          db.queryForList(
              "SELECT r2.id FROM recipe r2 WHERE (EXISTS(SELECT 1 FROM user_favorite f WHERE f.recipe_id=r2.id AND f.user_id=?)"
                  + " OR EXISTS(SELECT 1 FROM recipe_cook c WHERE c.recipe_id=r2.id AND c.user_id=?))"
                  + " AND NOT EXISTS(SELECT 1 FROM cooking_history h WHERE h.recipe_id=r2.id AND h.user_id=? AND h.cooked_at > DATE_SUB(NOW(), INTERVAL 21 DAY))"
                  + " AND r2.id IN ("
                  + placeholders
                  + ")",
              Long.class,
              ncArgs.toArray()));

      // 同家庭群成员（或当前厨房成员）谁标过爱吃这道菜：即便当前顶栏停在私人厨房，也展示同群家人的爱吃角标
      boolean sharedKitchenSelected = false;
      if (kitchen != null) {
        List<Integer> pRows =
            db.queryForList(
                "SELECT COALESCE(gc.personal, 0) FROM kitchen k JOIN group_chat gc ON gc.id = k.group_id WHERE k.id = ?",
                Integer.class,
                kitchen);
        sharedKitchenSelected = !pRows.isEmpty() && pRows.get(0) != null && pRows.get(0) == 0;
      }
      if (sharedKitchenSelected) {
        var lkArgs = new ArrayList<Object>();
        lkArgs.add(kitchen);
        lkArgs.add(kitchen);
        lkArgs.addAll(ids);
        db.query(
            "SELECT l.recipe_id, COALESCE(NULLIF(TRIM(gm.nickname),''), u.username) AS who"
                + " FROM user_recipe_like l"
                + " JOIN kitchen k ON k.id = ?"
                + " JOIN group_member gm ON gm.group_id = k.group_id AND gm.user_id = l.user_id"
                + " JOIN user u ON u.id = l.user_id"
                + " WHERE k.id = ? AND l.recipe_id IN ("
                + placeholders
                + ")",
            rs -> {
              long rid = rs.getLong("recipe_id");
              String who = rs.getString("who");
              if (who != null && !who.isBlank()) {
                familyLoverByRecipe.merge(rid, who, (a, b) -> a.contains(b) ? a : a + "、" + b);
              }
            },
            lkArgs.toArray());
      } else {
        var lkArgs = new ArrayList<Object>();
        lkArgs.add(user);
        lkArgs.addAll(ids);
        db.query(
            "SELECT l.recipe_id, COALESCE(MAX(NULLIF(TRIM(gm.nickname),'')), u.username) AS who"
                + " FROM user_recipe_like l"
                + " JOIN user u ON u.id = l.user_id"
                + " JOIN group_member gm ON gm.user_id = l.user_id"
                + " WHERE gm.group_id IN (SELECT group_id FROM group_member WHERE user_id = ?)"
                + " AND l.recipe_id IN ("
                + placeholders
                + ")"
                + " GROUP BY l.recipe_id, u.id, u.username",
            rs -> {
              long rid = rs.getLong("recipe_id");
              String who = rs.getString("who");
              if (who != null && !who.isBlank()) {
                familyLoverByRecipe.merge(rid, who, (a, b) -> a.contains(b) ? a : a + "、" + b);
              }
            },
            lkArgs.toArray());
      }
    }

    Map<Long, Recipe> byId = new HashMap<>();
    for (Recipe recipe : rows) {
      Long rid = recipe.getId();
      recipe.setTags(tags.stream().filter(t -> rid.equals(t.getRecipeId())).toList());
      List<String> ingList = recipeIngNames.getOrDefault(rid, List.of());
      if (!ingList.isEmpty()) {
        recipe.setIngredientPreview(String.join(" · ", ingList.subList(0, Math.min(6, ingList.size()))));
      }
      recipe.setIsFavorite(favorites.contains(rid));
      recipe.setCanDelete(access.canDelete(recipe, user));
      recipe.setRecommendReason(
          computeReasonBadge(
              recipe,
              user,
              recipeIngIds.getOrDefault(rid, Set.of()),
              freshStock,
              memoWords,
              familyLoverByRecipe.get(rid),
              longNoCook.contains(rid),
              english));
      byId.put(rid, recipe);
    }
    var result = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    likes.markLiked(result, user);
    return result;
  }

  private String computeReasonBadge(
      Recipe recipe,
      Long user,
      Set<Long> recipeIngIds,
      List<StockItemLite> freshStock,
      List<String> memoWords,
      String familyLover,
      boolean isLongNoCook,
      boolean english) {
    String rName = recipe.getName() == null ? "" : recipe.getName();
    // 1. 优先命中临期生鲜
    for (StockItemLite st : freshStock) {
      if (st.expiring() && matchesStockItem(rName, recipeIngIds, st)) {
        return english ? "⏰ Uses expiring " + st.name() : "⏰ 可消耗临期" + st.name();
      }
    }
    // 2. 命中冰箱现有生鲜主料
    for (StockItemLite st : freshStock) {
      if (matchesStockItem(rName, recipeIngIds, st)) {
        return english ? "🧊 Have " + st.name() : "🧊 冰箱有" + st.name();
      }
    }
    // 3. 呼应冰箱公告板备忘
    for (String mw : memoWords) {
      if (rName.contains(mw)) {
        return english ? "📌 Memo: " + mw : "📌 公告板提过" + mw;
      }
    }
    // 4. 家人爱吃
    if (familyLover != null && !familyLover.isBlank()) {
      String displayWho = familyLover.length() > 10 ? familyLover.substring(0, 10) + "…" : familyLover;
      return english ? "❤️ Loved by " + displayWho : "❤️ " + displayWho + "爱吃";
    }
    // 5. 久未翻牌唤醒
    if (isLongNoCook) {
      return english ? "⏳ Long time no cook" : "⏳ 好久没做啦";
    }
    // 6. 家人/群共享私房菜
    if (user != null && "group".equals(recipe.getVisibility()) && !user.equals(recipe.getCreatorId())) {
      return english ? "✨ Family shared" : "✨ 家人分享";
    }
    return null;
  }

  private boolean matchesStockItem(String recipeName, Set<Long> recipeIngIds, StockItemLite st) {
    if (st.ingredientId() != null && recipeIngIds.contains(st.ingredientId())) return true;
    return st.name() != null && st.name().length() >= 2 && recipeName.contains(st.name());
  }

  @Transactional
  public Recipe adapt(Long id, Long user, Long kitchen) {
    var r = recipes.getRecipeDetail(id, user);
    Long originalCreatorId = r.getCreatorId();
    kitchens.requireMember(kitchen, user);
    r.setSourceRecipeId(id);
    r.setSourceRecipeName(r.getName());
    r.setName(r.getName().substring(0, Math.min(90, r.getName().length())) + " · 我的做法");
    r.setId(null);
    r.setCreatorId(user);
    r.setVisibility("public".equals(r.getVisibility()) ? "public" : "private");
    r.setSharedGroupIds("[]");
    r.setKitchenId(kitchen);
    r.setOwnerGroupId(null);
    List<RestaurantLink> restaurantLinks =
        user != null && user.equals(originalCreatorId) ? r.getRestaurantLinks() : List.of();
    return recipes.createRecipe(
        r, r.getTags(), r.getIngredients(), r.getSteps(), List.of(), r.getExternalRecipes(), restaurantLinks);
  }

  @Transactional
  public void known(Long id, Long user, boolean known) {
    access.requireRead(id, user);
    if (known)
      db.update(
          "INSERT IGNORE INTO recipe_cook(recipe_id,user_id,skill_level) VALUES(?,?,3)", id, user);
    else db.update("DELETE FROM recipe_cook WHERE recipe_id=? AND user_id=?", id, user);
  }

  public List<CookingHistory> records(Long id, Long user) {
    access.requireRead(id, user);
    return db.query(
        "SELECT *, DATE_FORMAT(cooked_at, '%Y-%m-%dT%H:%i:%s') AS cooked_at_text"
            + " FROM cooking_history WHERE recipe_id=? AND user_id=?"
            + " ORDER BY cooked_at DESC,id DESC",
        (r, n) -> {
          var h = new CookingHistory();
          h.setId(r.getLong("id"));
          h.setRecipeId(id);
          h.setUserId(user);
          h.setCookedAt(java.time.LocalDateTime.parse(r.getString("cooked_at_text")));
          h.setNotes(r.getString("notes"));
          h.setImages(r.getString("images"));
          return h;
        },
        id,
        user);
  }

  public List<CookingHistory> allRecords(Long user, Long recipeId) {
    String sql =
        "SELECT h.*, DATE_FORMAT(h.cooked_at, '%Y-%m-%dT%H:%i:%s') AS cooked_at_text,"
            + " r.name AS recipe_name, r.cover_image AS recipe_cover"
            + " FROM cooking_history h LEFT JOIN recipe r ON r.id=h.recipe_id"
            + " WHERE h.user_id=?"
            + (recipeId == null ? "" : " AND h.recipe_id=?")
            + " ORDER BY h.cooked_at DESC,h.id DESC";
    Object[] args = recipeId == null ? new Object[] {user} : new Object[] {user, recipeId};
    return db.query(
        sql,
        (r, n) -> {
          var h = new CookingHistory();
          h.setId(r.getLong("id"));
          h.setRecipeId(r.getLong("recipe_id"));
          h.setUserId(user);
          h.setCookedAt(java.time.LocalDateTime.parse(r.getString("cooked_at_text")));
          h.setNotes(r.getString("notes"));
          h.setImages(r.getString("images"));
          h.setRecipeName(r.getString("recipe_name"));
          h.setRecipeCover(r.getString("recipe_cover"));
          return h;
        },
        args);
  }

  @Transactional
  public void record(Long id, Long user, CookingHistory h) {
    access.requireRead(id, user);
    if (h.getNotes() == null
        || h.getNotes().isBlank()
        || h.getNotes().length() > 10000
        || h.getCookedAt() == null) throw new ApiException(400, "请填写做菜日期和心得");
    try {
      String[] images =
          json.readValue(h.getImages() == null ? "[]" : h.getImages(), String[].class);
      if (images.length > 20) throw new ApiException(400, "最多20张图片");
      for (String url : images) media.requireOwned(url, user);
      db.update(
          "INSERT INTO cooking_history(recipe_id,user_id,cooked_at,notes,images) VALUES(?,?,?,?,?)",
          id,
          user,
          h.getCookedAt(),
          h.getNotes(),
          json.writeValueAsString(images));
      meals.markCookedByRecipe(user, id);
    } catch (ApiException e) {
      throw e;
    } catch (Exception e) {
      throw new ApiException(400, "记录格式不正确");
    }
  }

  private static Set<String> selections(String csv, int maxItems, int maxLength) {
    if (csv == null || csv.length() > maxItems * (maxLength + 1)) throw new ApiException(400, "筛选参数不合法");
    if (csv.isBlank()) return Set.of();
    var values = new LinkedHashSet<>(Arrays.asList(csv.split(",", -1)));
    if (values.size() > maxItems || values.stream().anyMatch(v -> v.isBlank() || v.length() > maxLength))
      throw new ApiException(400, "筛选参数不合法");
    return values;
  }
}
