package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Kitchen;
import com.familyrecipes.entity.MealArrangement;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.model.Message;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MealService {
  private static final String SELECT_MEAL =
      "SELECT m.*, COALESCE(gc.personal, 0) AS personal_kitchen"
          + " FROM meal_arrangement m"
          + " LEFT JOIN kitchen k ON k.id = m.kitchen_id"
          + " LEFT JOIN group_chat gc ON gc.id = k.group_id";

  @Autowired JdbcTemplate db;
  @Autowired ObjectMapper json;
  @Autowired KitchenService kitchens;
  @Autowired RecipeAccessService recipes;
  @Autowired GroupChatMapper groups;
  @Autowired MessageService messages;
  @Autowired com.familyrecipes.mapper.RecipeMapper recipeMapper;

  private String encode(Object x) {
    try {
      return json.writeValueAsString(x);
    } catch (Exception e) {
      throw new ApiException(400, "内容格式不正确");
    }
  }

  private MealArrangement row(java.sql.ResultSet r, int n) throws java.sql.SQLException {
    var m = new MealArrangement();
    m.setId(r.getLong("id"));
    m.setOwnerId(r.getLong("owner_id"));
    m.setKitchenId(r.getLong("kitchen_id"));
    m.setKind(r.getString("kind"));
    m.setTitle(r.getString("title"));
    m.setMeal(r.getString("meal"));
    try {
      m.setInkColor(r.getString("ink_color"));
    } catch (java.sql.SQLException ignored) {
    }
    try {
      m.setResponderId((Long) r.getObject("responder_id"));
      m.setResponderName(r.getString("responder_name"));
    } catch (java.sql.SQLException ignored) {
    }
    try {
      m.setPersonalKitchen(r.getInt("personal_kitchen") == 1);
    } catch (java.sql.SQLException ignored) {
    }
    m.setRevision(r.getInt("revision"));
    m.setSourceId((Long) r.getObject("source_id"));
    var date = r.getDate("meal_date");
    m.setMealDate(date == null ? null : date.toLocalDate());
    try {
      m.setDishes(
          new ArrayList<>(
              Arrays.asList(json.readValue(r.getString("dishes"), MealArrangement.Dish[].class))));
      m.setShopping(
          new ArrayList<>(
              Arrays.asList(
                  json.readValue(r.getString("shopping"), MealArrangement.Shopping[].class))));
    } catch (Exception e) {
      throw new java.sql.SQLException(e);
    }
    return m;
  }

  /** 对厨房行加排他锁，串行化同一台冰箱上的并发点菜、合并与状态切换，彻底杜绝并发幻读双插与覆盖丢菜。 */
  private void lockKitchen(Long kitchenId) {
    if (kitchenId != null) {
      db.queryForList("SELECT id FROM kitchen WHERE id = ? FOR UPDATE", Long.class, kitchenId);
    }
  }

  private String memberDisplayName(Long groupId, Long userId) {
    if (userId == null) return "";
    var names =
        db.queryForList(
            "SELECT COALESCE(NULLIF(TRIM(gm.nickname), ''), u.username)"
                + " FROM user u LEFT JOIN group_member gm ON gm.user_id = u.id AND gm.group_id = ?"
                + " WHERE u.id = ?",
            String.class,
            groupId,
            userId);
    return names.isEmpty() || names.get(0) == null ? "" : names.get(0);
  }

  private boolean isPersonalGroup(Long groupId) {
    if (groupId == null) return true;
    Integer flag =
        db.queryForList("SELECT COALESCE(personal, 0) FROM group_chat WHERE id = ?", Integer.class, groupId)
            .stream()
            .findFirst()
            .orElse(0);
    return flag != null && flag == 1;
  }

  /** 统一冰箱 4 餐次槽位名（兼容历史“加餐”与英文客户端值，避免同槽双贴或英文保存 400）。 */
  static String canonicalSlot(String meal) {
    if (meal == null) return "";
    return switch (meal.trim().toLowerCase(Locale.ROOT)) {
      case "早餐", "breakfast" -> "早餐";
      case "午餐", "lunch" -> "午餐";
      case "晚餐", "dinner" -> "晚餐";
      case "夜宵", "加餐", "late-night", "latenight", "snack" -> "夜宵";
      case "" -> "";
      default -> meal.trim();
    };
  }

  private List<MealArrangement> findSlotRowsLocked(Long kitchenId, LocalDate mealDate, String slot) {
    if (kitchenId == null || mealDate == null || slot == null || slot.isBlank()) {
      return List.of();
    }
    if ("夜宵".equals(slot)) {
      return db.query(
          SELECT_MEAL
              + " WHERE m.kitchen_id = ? AND m.meal_date = ? AND m.meal IN ('夜宵', '加餐')"
              + " ORDER BY CASE WHEN m.kind = 'prep' THEN 0 ELSE 1 END, m.id ASC FOR UPDATE",
          this::row,
          kitchenId,
          mealDate);
    }
    return db.query(
        SELECT_MEAL
            + " WHERE m.kitchen_id = ? AND m.meal_date = ? AND m.meal = ?"
            + " ORDER BY CASE WHEN m.kind = 'prep' THEN 0 ELSE 1 END, m.id ASC FOR UPDATE",
        this::row,
        kitchenId,
        mealDate,
        slot);
  }

  /** 共享厨房内所有成员天然共见这台冰箱上的全部点菜/备菜贴。 */
  public List<MealArrangement> list(Long user, Long kitchen) {
    kitchens.requireMember(kitchen, user);
    return db.query(
        SELECT_MEAL
            + " WHERE m.kitchen_id = ? AND ("
            + " m.owner_id = ?"
            + " OR EXISTS(SELECT 1 FROM kitchen k2 JOIN group_member gm ON gm.group_id = k2.group_id WHERE k2.id = m.kitchen_id AND gm.user_id = ?)"
            + " OR EXISTS(SELECT 1 FROM meal_share s JOIN group_member g ON g.group_id = s.group_id WHERE s.meal_id = m.id AND g.user_id = ?)"
            + ") ORDER BY m.updated_at DESC, m.id DESC",
        this::row,
        kitchen,
        user,
        user,
        user);
  }

  public MealArrangement get(Long id, Long user) {
    var rows =
        db.query(
            SELECT_MEAL
                + " WHERE m.id = ? AND ("
                + " m.owner_id = ?"
                + " OR EXISTS(SELECT 1 FROM kitchen k2 JOIN group_member gm ON gm.group_id = k2.group_id WHERE k2.id = m.kitchen_id AND gm.user_id = ?)"
                + " OR EXISTS(SELECT 1 FROM meal_share s JOIN group_member g ON g.group_id = s.group_id WHERE s.meal_id = m.id AND g.user_id = ?)"
                + ")",
            this::row,
            id,
            user,
            user,
            user);
    if (rows.isEmpty()) throw new ApiException(404, "菜单不存在或不可访问");
    return rows.get(0);
  }

  @Transactional
  public MealArrangement save(MealArrangement m, Long user) {
    if (m.getKitchenId() == null && m.getId() != null) {
      m.setKitchenId(get(m.getId(), user).getKitchenId());
    }
    Kitchen kitchen = kitchens.requireMember(m.getKitchenId(), user);
    lockKitchen(kitchen.getId());

    String reqKind = Objects.toString(m.getKind(), "");
    if (!Set.of("order", "prep").contains(reqKind)
        || m.getTitle() == null
        || m.getTitle().isBlank()
        || m.getTitle().length() > 100) {
      throw new ApiException(400, "请填写菜单名称和类型");
    }
    String normMeal = canonicalSlot(m.getMeal());
    if (!Set.of("", "早餐", "午餐", "晚餐", "加餐", "夜宵").contains(normMeal)) {
      throw new ApiException(400, "餐次不合法");
    }
    if (m.getInkColor() != null && m.getInkColor().length() > 16) {
      throw new ApiException(400, "笔色标识不合法");
    }
    List<MealArrangement.Dish> inDishes = m.getDishes() == null ? List.of() : m.getDishes();
    List<MealArrangement.Shopping> inShopping = m.getShopping() == null ? List.of() : m.getShopping();
    if (inDishes.size() > 100 || inShopping.size() > 200) {
      throw new ApiException(400, "菜单项目过多");
    }

    Long groupId = kitchen.getGroupId();
    boolean personal = isPersonalGroup(groupId);
    String actorName = memberDisplayName(groupId, user);

    // 确定要写入或合并的目标记录（保证同一厨房 + 同一日期 + 同一餐次永远只有唯一一张贴纸）
    MealArrangement base = null;
    Long obsoleteIdToDelete = null;
    boolean additiveMerge = Boolean.TRUE.equals(m.getMergeOnly());

    if (m.getId() != null) {
      var locked =
          db.query(SELECT_MEAL + " WHERE m.id = ? FOR UPDATE", this::row, m.getId());
      if (locked.isEmpty()) throw new ApiException(404, "菜单不存在或已被移除");
      MealArrangement currentById = locked.get(0);
      if (!Objects.equals(currentById.getKitchenId(), kitchen.getId())) {
        throw new ApiException(400, "不能更换已保存菜单的厨房");
      }
      // 检查是否被改到了同一个日期+餐次的另一张已有贴纸上：若是，自动合并进目标槽位并清理旧重复记录
      List<MealArrangement> slotRows = findSlotRowsLocked(kitchen.getId(), m.getMealDate(), normMeal);
      MealArrangement otherOnSlot =
          slotRows.stream().filter(r -> !Objects.equals(r.getId(), currentById.getId())).findFirst().orElse(null);
      if (otherOnSlot != null) {
        base = otherOnSlot;
        obsoleteIdToDelete = currentById.getId();
        additiveMerge = true;
      } else {
        base = currentById;
        // 并发冲突检测：若客户端 revision 落后于数据库最新 revision，自动转为增量合并，不抛 409、不丢他人刚加的菜！
        if (m.getRevision() == null || !Objects.equals(m.getRevision(), currentById.getRevision())) {
          additiveMerge = true;
        }
      }
    } else {
      // 新建贴纸：若该日期+餐次已存在贴纸（例如两人同时点同一顿晚饭），自动合并进已有贴纸！
      List<MealArrangement> slotRows = findSlotRowsLocked(kitchen.getId(), m.getMealDate(), normMeal);
      if (!slotRows.isEmpty()) {
        base = slotRows.get(0);
        additiveMerge = true;
      } else if (m.getSourceId() != null) {
        // 兼容旧版传 sourceId 转备菜：若源贴纸就在同一间厨房，直接原地升级源贴纸，绝不分裂新行
        MealArrangement src = get(m.getSourceId(), user);
        if (Objects.equals(src.getKitchenId(), kitchen.getId())) {
          base = src;
          additiveMerge = true;
        }
      }
    }

    // 搜集原有已绑定过的菜谱 ID，避免成员 B 加菜时因成员 A 先前绑过的旧菜谱校验失败
    Set<Long> existingRecipeIds = new HashSet<>();
    if (base != null && base.getDishes() != null) {
      for (var d : base.getDishes()) {
        if (d.getRecipeId() != null) existingRecipeIds.add(d.getRecipeId());
      }
    }

    for (var d : inDishes) {
      if (d.getName() == null || d.getName().isBlank() || d.getName().length() > 100) {
        throw new ApiException(400, "菜名须为1至100字");
      }
      if (d.getRecipeId() != null && !existingRecipeIds.contains(d.getRecipeId())) {
        recipes.requireRead(d.getRecipeId(), user);
      }
      if (d.getIngredients() != null) {
        if (d.getIngredients().size() > 100) throw new ApiException(400, "每道菜的食材过多");
        for (var item : d.getIngredients()) {
          if (item == null || item.isBlank() || item.length() > 200) {
            throw new ApiException(400, "食材名称须为1至200字");
          }
        }
      }
    }
    for (var s : inShopping) {
      if (s.getName() == null || s.getName().isBlank() || s.getName().length() > 200) {
        throw new ApiException(400, "采购项目须为1至200字");
      }
    }

    List<MealArrangement.Shopping> mergedShopping =
        mergeShoppingLists(base == null ? List.of() : base.getShopping(), inShopping, additiveMerge);

    // 状态演进：一旦进入 prep（或已添加采购项），保持 prep 不回退到 order
    String effectiveKind =
        (base != null && "prep".equals(base.getKind()))
                || "prep".equals(reqKind)
                || !mergedShopping.isEmpty()
            ? "prep"
            : "order";

    boolean alreadyPreppingWithList =
        base != null
            && "prep".equals(base.getKind())
            && base.getShopping() != null
            && !base.getShopping().isEmpty();

    List<MealArrangement.Dish> finalDishes =
        mergeDishLists(
            base == null ? List.of() : base.getDishes(),
            inDishes,
            user,
            actorName,
            additiveMerge,
            alreadyPreppingWithList);

    Long responderId = base != null ? base.getResponderId() : null;
    String responderName = base != null ? base.getResponderName() : null;
    if ("prep".equals(effectiveKind) && responderId == null) {
      responderId = user;
      responderName = actorName;
    }

    String finalTitle =
        !finalDishes.isEmpty() && (base != null && additiveMerge)
            ? (base.getTitle() != null && !base.getTitle().isBlank() ? base.getTitle() : m.getTitle().trim())
            : m.getTitle().trim();
    String finalInk =
        m.getInkColor() != null
            ? m.getInkColor()
            : (base != null ? base.getInkColor() : null);
    LocalDate finalDate = m.getMealDate() != null ? m.getMealDate() : (base != null ? base.getMealDate() : null);
    String finalMeal = !normMeal.isBlank() ? normMeal : (base != null ? canonicalSlot(base.getMeal()) : "");

    Long savedId;
    if (base == null) {
      var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
      Long fRespId = responderId;
      String fRespName = responderName;
      db.update(
          c -> {
            var p =
                c.prepareStatement(
                    "INSERT INTO meal_arrangement("
                        + "owner_id,kitchen_id,kind,title,meal_date,meal,ink_color,responder_id,responder_name,dishes,shopping,source_id)"
                        + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            p.setObject(1, user);
            p.setObject(2, kitchen.getId());
            p.setString(3, effectiveKind);
            p.setString(4, finalTitle);
            p.setObject(5, finalDate);
            p.setString(6, finalMeal);
            p.setString(7, finalInk);
            p.setObject(8, fRespId);
            p.setString(9, fRespName);
            p.setString(10, encode(finalDishes));
            p.setString(11, encode(mergedShopping));
            p.setObject(12, m.getSourceId());
            return p;
          },
          key);
      savedId = key.getKey().longValue();
    } else {
      savedId = base.getId();
      db.update(
          "UPDATE meal_arrangement SET"
              + " kind=?,title=?,meal_date=?,meal=?,ink_color=?,responder_id=?,responder_name=?,dishes=?,shopping=?,revision=revision+1"
              + " WHERE id=?",
          effectiveKind,
          finalTitle,
          finalDate,
          finalMeal,
          finalInk,
          responderId,
          responderName,
          encode(finalDishes),
          encode(mergedShopping),
          savedId);
      if (obsoleteIdToDelete != null && !Objects.equals(obsoleteIdToDelete, savedId)) {
        db.update("DELETE FROM meal_share WHERE meal_id=?", obsoleteIdToDelete);
        db.update("DELETE FROM meal_arrangement WHERE id=?", obsoleteIdToDelete);
      }
    }

    ensureSharedWithKitchenGroup(savedId, groupId, personal, finalDishes);
    MealArrangement savedMeal = get(savedId, user);
    // 已有贴纸上新增了菜品时，自动在所属共享家庭群内发卡片通知
    if (base != null && !personal) {
      Set<String> oldKeys = new HashSet<>();
      if (base.getDishes() != null) {
        for (var od : base.getDishes()) oldKeys.add(dishMatchKey(od));
      }
      List<String> addedNames =
          finalDishes.stream()
              .filter(fd -> !oldKeys.contains(dishMatchKey(fd)))
              .map(MealArrangement.Dish::getName)
              .limit(4)
              .toList();
      if (!addedNames.isEmpty()) {
        notifyMealLifecycle(
            savedMeal,
            user,
            "点菜：" + actorName + " 加菜（" + String.join("、", addedNames) + "）");
      }
    }
    return savedMeal;
  }

  /** 原地认领/进入备菜状态（不克隆新贴纸；若同槽位有历史重复行一并合并清理，并自动通知共享家庭群）。 */
  @Transactional
  public MealArrangement claimPrep(Long id, Long user) {
    var existing = get(id, user);
    Kitchen kitchen = kitchens.requireMember(existing.getKitchenId(), user);
    lockKitchen(kitchen.getId());

    var locked = db.query(SELECT_MEAL + " WHERE m.id = ? FOR UPDATE", this::row, id);
    if (locked.isEmpty()) throw new ApiException(404, "菜单不存在");
    MealArrangement target = locked.get(0);
    boolean wasAlreadyPrep = "prep".equals(target.getKind());

    Long groupId = kitchen.getGroupId();
    boolean personal = isPersonalGroup(groupId);
    String actorName = memberDisplayName(groupId, user);
    String slot = canonicalSlot(target.getMeal());

    // 若同日期+同餐次存在历史遗留的多条记录，合并到当前这张唯一贴纸上
    List<MealArrangement> siblings = findSlotRowsLocked(kitchen.getId(), target.getMealDate(), slot);
    List<MealArrangement.Dish> dishes = new ArrayList<>(target.getDishes() == null ? List.of() : target.getDishes());
    List<MealArrangement.Shopping> shopping = new ArrayList<>(target.getShopping() == null ? List.of() : target.getShopping());
    for (MealArrangement sib : siblings) {
      if (Objects.equals(sib.getId(), target.getId())) continue;
      dishes = mergeDishLists(dishes, sib.getDishes(), sib.getOwnerId(), "", true, false);
      shopping = mergeShoppingLists(shopping, sib.getShopping(), true);
      db.update("DELETE FROM meal_share WHERE meal_id=?", sib.getId());
      db.update("DELETE FROM meal_arrangement WHERE id=?", sib.getId());
    }

    Long respId = target.getResponderId() != null ? target.getResponderId() : user;
    String respName =
        (target.getResponderName() != null && !target.getResponderName().isBlank())
            ? target.getResponderName()
            : actorName;

    db.update(
        "UPDATE meal_arrangement SET kind='prep', meal=?, responder_id=?, responder_name=?, dishes=?, shopping=?, revision=revision+1 WHERE id=?",
        slot.isBlank() ? target.getMeal() : slot,
        respId,
        respName,
        encode(dishes),
        encode(shopping),
        target.getId());
    ensureSharedWithKitchenGroup(target.getId(), groupId, personal, dishes);
    MealArrangement updated = get(target.getId(), user);
    if (!wasAlreadyPrep && !personal) {
      notifyMealLifecycle(
          updated,
          user,
          "备菜：🧑‍🍳 " + actorName + " 开始备菜 · " + mealTimeSummary(updated));
    }
    return updated;
  }

  /**
   * 菜品列表合并策略：
   * - additiveOnly = true（并发保存 / 同槽追加）：保留老列表中全部菜品，仅把新列表中尚未存在的菜追加进去，绝不冲掉他人刚点的菜；
   * - additiveOnly = false（正常最新版本编辑）：按用户编辑后的顺序保存，但保留原菜品的点菜人署名、完成勾选状态及已有备菜食材。
   */
  static List<MealArrangement.Dish> mergeDishLists(
      List<MealArrangement.Dish> oldList,
      List<MealArrangement.Dish> incomingList,
      Long actorId,
      String actorName,
      boolean additiveOnly,
      boolean alreadyPreppingWithList) {
    List<MealArrangement.Dish> safeOld = oldList == null ? List.of() : oldList;
    List<MealArrangement.Dish> safeIn = incomingList == null ? List.of() : incomingList;

    Map<String, MealArrangement.Dish> oldByKey = new LinkedHashMap<>();
    for (var d : safeOld) {
      oldByKey.putIfAbsent(dishMatchKey(d), d);
    }

    if (additiveOnly) {
      Map<String, MealArrangement.Dish> merged = new LinkedHashMap<>(oldByKey);
      for (var in : safeIn) {
        String k = dishMatchKey(in);
        MealArrangement.Dish prev = merged.get(k);
        if (prev != null) {
          // 合并可能新增的关联 recipeId 或食材明细，保留原有的点菜人与完成状态
          if (prev.getRecipeId() == null && in.getRecipeId() != null) {
            prev.setRecipeId(in.getRecipeId());
          }
          if (in.getIngredients() != null && !in.getIngredients().isEmpty()) {
            List<String> union = new ArrayList<>(prev.getIngredients() == null ? List.of() : prev.getIngredients());
            for (String ing : in.getIngredients()) {
              if (!union.contains(ing)) union.add(ing);
            }
            prev.setIngredients(union);
            prev.setAddedAfterPrep(false);
          }
        } else if (merged.size() < 100) {
          merged.put(k, stampNewDish(in, actorId, actorName, alreadyPreppingWithList));
        }
      }
      return new ArrayList<>(merged.values());
    }

    List<MealArrangement.Dish> result = new ArrayList<>();
    for (var in : safeIn) {
      if (result.size() >= 100) break;
      MealArrangement.Dish prev = oldByKey.get(dishMatchKey(in));
      if (prev != null) {
        var copy = new MealArrangement.Dish();
        copy.setName(in.getName().trim());
        copy.setRecipeId(in.getRecipeId() != null ? in.getRecipeId() : prev.getRecipeId());
        List<String> ings =
            (in.getIngredients() != null && !in.getIngredients().isEmpty())
                ? in.getIngredients()
                : prev.getIngredients();
        copy.setIngredients(ings);
        copy.setCooked(in.isCooked() || prev.isCooked());
        copy.setCookedAt(copy.isCooked() ? (prev.getCookedAt() != null ? prev.getCookedAt() : java.time.Instant.now()) : null);
        copy.setAddedBy(prev.getAddedBy() != null ? prev.getAddedBy() : actorId);
        copy.setAddedByName(
            (prev.getAddedByName() != null && !prev.getAddedByName().isBlank())
                ? prev.getAddedByName()
                : actorName);
        // 一旦录入了该菜食材，自动消除“新加待补食材”提醒标记
        boolean hasIngs = ings != null && !ings.isEmpty();
        copy.setAddedAfterPrep(!hasIngs && prev.isAddedAfterPrep());
        result.add(copy);
      } else {
        result.add(stampNewDish(in, actorId, actorName, alreadyPreppingWithList));
      }
    }
    return result;
  }

  private static MealArrangement.Dish stampNewDish(
      MealArrangement.Dish in, Long actorId, String actorName, boolean alreadyPreppingWithList) {
    var d = new MealArrangement.Dish();
    d.setName(in.getName().trim());
    d.setRecipeId(in.getRecipeId());
    d.setIngredients(in.getIngredients());
    d.setCooked(in.isCooked());
    d.setCookedAt(in.getCookedAt());
    d.setAddedBy(in.getAddedBy() != null ? in.getAddedBy() : actorId);
    d.setAddedByName(
        (in.getAddedByName() != null && !in.getAddedByName().isBlank())
            ? in.getAddedByName()
            : actorName);
    boolean hasIngs = in.getIngredients() != null && !in.getIngredients().isEmpty();
    d.setAddedAfterPrep(alreadyPreppingWithList && !hasIngs);
    return d;
  }

  private static String dishMatchKey(MealArrangement.Dish d) {
    if (d.getRecipeId() != null && d.getRecipeId() > 0) {
      return "r:" + d.getRecipeId();
    }
    return "n:" + (d.getName() == null ? "" : d.getName().trim().toLowerCase(Locale.ROOT));
  }

  static List<MealArrangement.Shopping> mergeShoppingLists(
      List<MealArrangement.Shopping> oldList,
      List<MealArrangement.Shopping> incomingList,
      boolean additiveOnly) {
    List<MealArrangement.Shopping> safeOld = oldList == null ? List.of() : oldList;
    List<MealArrangement.Shopping> safeIn = incomingList == null ? List.of() : incomingList;
    if (!additiveOnly) {
      return new ArrayList<>(safeIn);
    }
    Map<String, MealArrangement.Shopping> merged = new LinkedHashMap<>();
    for (var s : safeOld) {
      merged.put(s.getName().trim(), s);
    }
    for (var s : safeIn) {
      String key = s.getName().trim();
      MealArrangement.Shopping prev = merged.get(key);
      if (prev != null) {
        if (s.isDone()) prev.setDone(true);
      } else if (merged.size() < 200) {
        merged.put(key, s);
      }
    }
    return new ArrayList<>(merged.values());
  }

  /**
   * 1. 将贴纸关联至所属厨房群组（meal_share），让同厨房全员可看贴纸与关联菜谱；
   * 2. 在非私人的家庭共享厨房中，既然把菜谱点到了共享冰箱贴上，自动解除该菜谱的 private 状态，升级为对当前厨房群可见（group）。
   */
  private void ensureSharedWithKitchenGroup(
      Long mealId, Long groupId, boolean personalGroup, List<MealArrangement.Dish> dishes) {
    if (mealId == null || groupId == null) return;
    db.update("INSERT IGNORE INTO meal_share(meal_id, group_id) VALUES(?, ?)", mealId, groupId);
    if (personalGroup || dishes == null) return;

    for (var d : dishes) {
      Long rid = d.getRecipeId();
      if (rid == null) continue;
      var rows =
          db.queryForList(
              "SELECT visibility, owner_group_id, shared_group_ids FROM recipe WHERE id = ? AND deleted_at IS NULL",
              rid);
      if (rows.isEmpty()) continue;
      Map<String, Object> row = rows.get(0);
      String vis = Objects.toString(row.get("visibility"), "");
      if ("private".equals(vis)) {
        Set<Long> sharedIds = new LinkedHashSet<>();
        String rawJson = Objects.toString(row.get("shared_group_ids"), "[]");
        try {
          List<Long> parsed = json.readValue(rawJson, new TypeReference<List<Long>>() {});
          if (parsed != null) sharedIds.addAll(parsed);
        } catch (Exception ignored) {
        }
        sharedIds.add(groupId);
        Long ownerGroup =
            row.get("owner_group_id") instanceof Number num ? num.longValue() : groupId;
        db.update(
            "UPDATE recipe SET visibility = 'group', owner_group_id = ?, shared_group_ids = ? WHERE id = ?",
            ownerGroup,
            encode(sharedIds),
            rid);
      }
    }
  }

  /** 从冰箱门揭下/删除餐次贴纸（同厨房成员均可操作）。 */
  @Transactional
  public void delete(Long id, Long user) {
    var old = get(id, user);
    kitchens.requireMember(old.getKitchenId(), user);
    lockKitchen(old.getKitchenId());
    db.update("DELETE FROM meal_share WHERE meal_id=?", id);
    db.update("DELETE FROM meal_arrangement WHERE id=?", id);
  }

  /** 做菜结束时回写：把今天用户所在任意厨房菜单里同一道菜标记为已完成。 */
  @Transactional
  public int markCookedByRecipe(Long userId, Long recipeId) {
    if (userId == null || recipeId == null) return 0;
    var meals =
        db.query(
            SELECT_MEAL
                + " WHERE m.meal_date = ? AND (m.owner_id = ? OR EXISTS("
                + " SELECT 1 FROM kitchen k2 JOIN group_member gm ON gm.group_id = k2.group_id"
                + " WHERE k2.id = m.kitchen_id AND gm.user_id = ?)) ORDER BY m.id DESC",
            this::row,
            LocalDate.now(),
            userId,
            userId);
    int changed = 0;
    for (MealArrangement m : meals) {
      if (m.getDishes() == null || m.getDishes().isEmpty()) continue;
      lockKitchen(m.getKitchenId());
      boolean wasAllCooked = m.getDishes().stream().allMatch(MealArrangement.Dish::isCooked);
      boolean touched = false;
      for (MealArrangement.Dish d : m.getDishes()) {
        if (recipeId.equals(d.getRecipeId()) && !d.isCooked()) {
          d.setCooked(true);
          d.setCookedAt(java.time.Instant.now());
          touched = true;
        }
      }
      if (touched) {
        db.update(
            "UPDATE meal_arrangement SET dishes=?, revision=revision+1 WHERE id=?",
            encode(m.getDishes()),
            m.getId());
        changed++;
        boolean nowAllCooked = m.getDishes().stream().allMatch(MealArrangement.Dish::isCooked);
        if (!wasAllCooked && nowAllCooked) {
          MealArrangement updated = get(m.getId(), userId);
          notifyMealCompleted(updated, userId);
        }
      }
    }
    return changed;
  }

  /** 手动勾选/取消某道菜已完成（同厨房成员均可勾选；当全部菜品均做完时自动通知家庭群）。 */
  @Transactional
  public MealArrangement setDishCooked(Long mealId, Long user, int index, boolean cooked) {
    var m = get(mealId, user);
    kitchens.requireMember(m.getKitchenId(), user);
    lockKitchen(m.getKitchenId());
    var fresh = db.query(SELECT_MEAL + " WHERE m.id = ? FOR UPDATE", this::row, mealId);
    if (fresh.isEmpty()) throw new ApiException(404, "菜单不存在");
    m = fresh.get(0);
    if (index < 0 || index >= m.getDishes().size()) throw new ApiException(400, "菜品不存在");
    boolean wasAllCooked = !m.getDishes().isEmpty() && m.getDishes().stream().allMatch(MealArrangement.Dish::isCooked);
    var dish = m.getDishes().get(index);
    dish.setCooked(cooked);
    dish.setCookedAt(cooked ? java.time.Instant.now() : null);
    db.update(
        "UPDATE meal_arrangement SET dishes=?, revision=revision+1 WHERE id=?",
        encode(m.getDishes()),
        mealId);
    MealArrangement updated = get(mealId, user);
    boolean nowAllCooked = !updated.getDishes().isEmpty() && updated.getDishes().stream().allMatch(MealArrangement.Dish::isCooked);
    if (!wasAllCooked && nowAllCooked) {
      notifyMealCompleted(updated, user);
    }
    return updated;
  }

  /** 一键把整顿饭全部标为已做完（或取消整顿完成），状态切换一目了然并自动在家庭群发送开饭通知。 */
  @Transactional
  public MealArrangement completeMeal(Long mealId, Long user, boolean cooked) {
    var m = get(mealId, user);
    kitchens.requireMember(m.getKitchenId(), user);
    lockKitchen(m.getKitchenId());
    var fresh = db.query(SELECT_MEAL + " WHERE m.id = ? FOR UPDATE", this::row, mealId);
    if (fresh.isEmpty()) throw new ApiException(404, "菜单不存在");
    m = fresh.get(0);
    boolean wasAllCooked = !m.getDishes().isEmpty() && m.getDishes().stream().allMatch(MealArrangement.Dish::isCooked);
    java.time.Instant now = java.time.Instant.now();
    for (var d : m.getDishes()) {
      d.setCooked(cooked);
      d.setCookedAt(cooked ? (d.getCookedAt() != null ? d.getCookedAt() : now) : null);
    }
    db.update(
        "UPDATE meal_arrangement SET dishes=?, revision=revision+1 WHERE id=?",
        encode(m.getDishes()),
        mealId);
    MealArrangement updated = get(mealId, user);
    if (cooked && !wasAllCooked && !updated.getDishes().isEmpty()) {
      notifyMealCompleted(updated, user);
    }
    return updated;
  }

  private String mealTimeSummary(MealArrangement m) {
    String datePart = m.getMealDate() == null ? "" : m.getMealDate().toString();
    String mealPart = Objects.toString(m.getMeal(), "").trim();
    String joined = (datePart + " " + mealPart).trim();
    return joined.isEmpty() ? m.getTitle() : joined;
  }

  private void notifyMealCompleted(MealArrangement m, Long actorId) {
    Kitchen k = kitchens.requireMember(m.getKitchenId(), actorId);
    if (isPersonalGroup(k.getGroupId())) return;
    String actorName = memberDisplayName(k.getGroupId(), actorId);
    notifyMealLifecycle(
        m,
        actorId,
        "备菜：🍲 开饭啦！" + mealTimeSummary(m) + " 已做好（" + actorName + "）");
  }

  /** 向该菜单关联的所有非私人群组（所属家庭厨房群 + 曾转发过的群）推送富卡片状态流转消息。 */
  private void notifyMealLifecycle(MealArrangement m, Long actorId, String firstLine) {
    if (m == null || m.getId() == null || actorId == null) return;
    List<Long> targetGroups =
        db.queryForList(
            "SELECT DISTINCT gc.id FROM group_chat gc"
                + " JOIN group_member gm ON gm.group_id = gc.id AND gm.user_id = ?"
                + " WHERE COALESCE(gc.personal, 0) = 0 AND ("
                + "   gc.id = (SELECT k.group_id FROM kitchen k WHERE k.id = ?)"
                + "   OR EXISTS(SELECT 1 FROM meal_share ms WHERE ms.meal_id = ? AND ms.group_id = gc.id)"
                + ")",
            Long.class,
            actorId,
            m.getKitchenId(),
            m.getId());
    if (targetGroups.isEmpty()) return;
    String dishLine =
        m.getDishes() == null
            ? ""
            : m.getDishes().stream()
                .limit(10)
                .map(MealArrangement.Dish::getName)
                .reduce((a, b) -> a + "、" + b)
                .orElse("");
    String body =
        firstLine
            + "\n"
            + mealTimeSummary(m)
            + "\n"
            + dishLine
            + "\nfamilyrecipes://meal/"
            + m.getId();
    for (Long gid : targetGroups) {
      try {
        messages.sendMessage(gid, actorId, body, Message.MessageType.text, null);
      } catch (Exception ignored) {
      }
    }
  }

  /** 备菜里没有菜谱的菜，直接存成自己的菜谱草稿，并把菜品回链到它（共享厨房自动设为群可见）。 */
  @Transactional
  public Map<String, Object> draftRecipeFromDish(Long mealId, Long user, int index) {
    var m = get(mealId, user);
    Kitchen kitchen = kitchens.requireMember(m.getKitchenId(), user);
    lockKitchen(kitchen.getId());
    var fresh = db.query(SELECT_MEAL + " WHERE m.id = ? FOR UPDATE", this::row, mealId);
    if (fresh.isEmpty()) throw new ApiException(404, "菜单不存在");
    m = fresh.get(0);
    if (index < 0 || index >= m.getDishes().size()) throw new ApiException(400, "菜品不存在");
    var dish = m.getDishes().get(index);
    if (dish.getRecipeId() != null) {
      return Map.of("recipeId", dish.getRecipeId(), "name", dish.getName(), "created", false);
    }
    boolean personal = isPersonalGroup(kitchen.getGroupId());
    var recipe = new com.familyrecipes.entity.Recipe();
    recipe.setName(dish.getName());
    recipe.setDescription("从「" + m.getTitle() + "」的菜单生成，可继续补充步骤");
    recipe.setCreatorId(user);
    recipe.setServings(2);
    recipe.setVisibility(personal ? "private" : "group");
    if (!personal) {
      recipe.setOwnerGroupId(kitchen.getGroupId());
      recipe.setSharedGroupIds(encode(List.of(kitchen.getGroupId())));
    }
    recipeMapper.insert(recipe);
    dish.setRecipeId(recipe.getId());
    db.update(
        "UPDATE meal_arrangement SET dishes=?, revision=revision+1 WHERE id=?",
        encode(m.getDishes()),
        mealId);
    ensureSharedWithKitchenGroup(mealId, kitchen.getGroupId(), personal, m.getDishes());
    return Map.of("recipeId", recipe.getId(), "name", recipe.getName(), "created", true);
  }

  @Transactional
  public Message share(Long id, Long group, Long user) {
    return share(id, group, user, null);
  }

  @Transactional
  public Message share(Long id, Long group, Long user, String clientId) {
    var m = get(id, user);
    kitchens.requireMember(m.getKitchenId(), user);
    if (group == null || groups.lockById(group) == null || !groups.isGroupMember(group, user)) {
      throw new ApiException(404, "群组不存在");
    }
    var previous = messages.findSharedMessage(user, clientId, group, "familyrecipes://meal/" + id);
    if (previous != null) return previous;
    db.update("INSERT IGNORE INTO meal_share(meal_id,group_id) VALUES(?,?)", id, group);
    return messages.sendMessage(
        group,
        user,
        "安排菜单："
            + m.getTitle()
            + "\n"
            + (m.getMealDate() == null ? "" : m.getMealDate() + " ")
            + Objects.toString(m.getMeal(), "")
            + "\n"
            + m.getDishes().stream()
                .limit(10)
                .map(MealArrangement.Dish::getName)
                .reduce((a, b) -> a + "、" + b)
                .orElse("")
            + "\nfamilyrecipes://meal/"
            + id,
        Message.MessageType.text,
        clientId);
  }
}
