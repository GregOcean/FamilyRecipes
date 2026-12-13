package com.familyrecipes.service;

import com.familyrecipes.entity.CookingStep;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.entity.RecipeIngredient;
import com.familyrecipes.entity.RecipeTag;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 零录入负担的菜谱智能辅助引擎：
 * 1. 保存菜谱时根据菜名/步骤/食材静默补全高频隐式检索标签（不覆盖用户手填标签）；
 * 2. 定义家庭默认底料白名单（葱姜蒜油盐酱醋等），让库存匹配只聚焦真正的生鲜主料；
 * 3. 从冰箱手写公告板提取当日食材意图词，并结合早/午/晚/周末饭点给出搜前灵感词。
 */
public final class RecipeSmartHelper {

  /** 家庭厨房默认常备底料：库存柔性匹配时自动忽略这些辅料，只要有核心生鲜主料即可命中推荐。 */
  public static final Set<String> PANTRY_STAPLES =
      Set.of(
          "盐", "食盐", "细盐", "海盐", "糖", "白糖", "白砂糖", "绵白糖", "冰糖", "红糖",
          "油", "食用油", "植物油", "花生油", "菜籽油", "玉米油", "橄榄油", "香油", "芝麻油", "猪油",
          "生抽", "老抽", "酱油", "味极鲜", "蒸鱼豉油", "蚝油", "醋", "陈醋", "香醋", "米醋", "白醋",
          "料酒", "黄酒", "淀粉", "玉米淀粉", "生粉", "土豆淀粉", "红薯淀粉",
          "葱", "小葱", "香葱", "大葱", "葱花", "葱段", "姜", "生姜", "姜片", "姜丝", "姜末",
          "蒜", "大蒜", "蒜瓣", "蒜末", "蒜片", "蒜蓉",
          "水", "清水", "凉水", "温水", "开水", "沸水", "冰水",
          "鸡精", "味精", "胡椒粉", "白胡椒粉", "黑胡椒粉", "黑胡椒", "五香粉", "十三香",
          "花椒", "干辣椒", "辣椒粉", "辣椒面", "八角", "桂皮", "香叶", "小茴香", "芝麻", "白芝麻", "熟白芝麻");

  private static final List<String> COMMON_FOOD_WORDS =
      List.of(
          "排骨", "五花肉", "猪肉", "里脊", "肉末", "牛肉", "牛腩", "肥牛", "牛排", "羊肉",
          "鸡翅", "鸡腿", "鸡胸", "鸡肉", "鸭", "鲈鱼", "带鱼", "三文鱼", "鳕鱼", "鱼",
          "虾仁", "大虾", "虾", "蛤蜊", "螃蟹", "鱿鱼",
          "鸡蛋", "豆腐", "腐竹", "豆干", "千张",
          "番茄", "西红柿", "土豆", "西蓝花", "西兰花", "花菜", "白菜", "娃娃菜", "生菜", "油麦菜", "菠菜", "菜心",
          "茄子", "豆角", "四季豆", "青椒", "彩椒", "黄瓜", "丝瓜", "冬瓜", "南瓜", "苦瓜", "秋葵", "芦笋",
          "香菇", "金针菇", "杏鲍菇", "蘑菇", "木耳", "银耳", "山药", "莲藕", "玉米", "萝卜", "胡萝卜", "笋",
          "意面", "面条", "米粉", "年糕", "饺子", "馄饨", "汤圆", "牛奶", "芝士");

  private RecipeSmartHelper() {}

  public static boolean isPantryStaple(String name) {
    if (name == null) return true;
    String n = name.trim();
    if (n.isEmpty()) return true;
    if (PANTRY_STAPLES.contains(n)) return true;
    return n.endsWith("盐") || n.endsWith("酱油") || n.endsWith("淀粉") || n.equals("葱姜蒜");
  }

  /** 保存/快记菜谱时静默补充隐式标签，不覆盖用户已填值，也不干扰前端表单。 */
  public static List<RecipeTag> enrichTags(
      Recipe recipe,
      List<RecipeTag> existing,
      List<RecipeIngredient> ingredients,
      List<CookingStep> steps) {
    List<RecipeTag> list = new ArrayList<>(existing == null ? List.of() : existing);
    String name = recipe == null || recipe.getName() == null ? "" : recipe.getName().trim();
    if (name.isEmpty()) return list;

    StringBuilder corpus = new StringBuilder(name);
    if (recipe.getDescription() != null) corpus.append(' ').append(recipe.getDescription());
    if (steps != null) {
      for (CookingStep s : steps) {
        if (s != null && s.getDescription() != null) corpus.append(' ').append(s.getDescription());
      }
    }
    String allText = corpus.toString();

    boolean hasTaste =
        list.stream()
            .anyMatch(
                t ->
                    "taste".equals(t.getTagType())
                        && t.getTagValue() != null
                        && !t.getTagValue().isBlank()
                        && !"待确认".equals(t.getTagValue().trim()));
    if (!hasTaste) {
      if (containsAny(name, "糖醋", "酸甜", "茄汁", "菠萝")) addTag(list, "taste", "酸甜");
      else if (containsAny(name, "麻辣", "水煮", "毛血旺")) addTag(list, "taste", "麻辣");
      else if (containsAny(name, "酸辣")) addTag(list, "taste", "酸辣");
      else if (containsAny(name, "香辣", "辣子", "剁椒", "回锅", "小炒肉", "宫保", "鱼香")) addTag(list, "taste", "香辣");
      else if (containsAny(name, "清蒸", "白灼", "上汤", "清炒", "白切", "清炖")) addTag(list, "taste", "清淡");
      else if (containsAny(name, "红烧", "酱爆", "葱油", "蒜蓉", "蚝油", "卤")) addTag(list, "taste", "鲜香");
    }

    // 菜式与餐次
    if (containsAny(name, "汤", "羹", "煲")) addTag(list, "dish_type", "汤");
    if (containsAny(name, "凉拌", "沙拉", "拍黄瓜", "口水鸡", "冷吃")) addTag(list, "dish_type", "凉菜");
    if (containsAny(name, "粥", "豆浆", "吐司", "三明治", "松饼", "煎蛋", "蛋饼", "燕麦")) {
      addTag(list, "meal_time", "早餐");
    }

    // 主料标签
    for (String word : COMMON_FOOD_WORDS) {
      if (name.contains(word)) {
        addTag(list, "main_ingredient", word.equals("西红柿") ? "番茄" : (word.equals("西兰花") ? "西蓝花" : word));
        break;
      }
    }

    // 快手菜隐式标记：未填超长耗时，且步骤精简、不含慢炖/隔夜发酵词
    Integer time = recipe.getCookingTime();
    int stepCount = steps == null ? 0 : steps.size();
    boolean slowWord = containsAny(allText, "炖1小时", "炖一小时", "煲1小时", "慢炖", "隔夜", "发酵", "腌制过夜");
    if ((time != null && time > 0 && time <= 25)
        || (time == null && stepCount <= 5 && !slowWord && containsAny(name, "炒", "拌", "滑", "煎", "蒸", "汤", "蛋", "豆腐"))) {
      addTag(list, "custom", "快手");
    }
    return list;
  }

  /** 从冰箱手写公告板文字中提取最多 3 个食材关键词（如“记得泡香菇” -> ["香菇"]）。 */
  public static List<String> extractMemoFoodKeywords(String memoContent) {
    if (memoContent == null || memoContent.isBlank()) return List.of();
    List<String> hits = new ArrayList<>();
    for (String word : COMMON_FOOD_WORDS) {
      if (memoContent.contains(word)) {
        String canonical = word.equals("西红柿") ? "番茄" : (word.equals("西兰花") ? "西蓝花" : word);
        if (!hits.contains(canonical)) {
          hits.add(canonical);
          if (hits.size() >= 3) break;
        }
      }
    }
    return hits;
  }

  /** 按当前时刻与是否周末生成搜前灵感词（中英自适应）。 */
  public static List<Map<String, String>> timeInspirationChips(LocalDateTime now, boolean english) {
    int h = now.getHour();
    DayOfWeek dow = now.getDayOfWeek();
    boolean weekend = dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
    List<Map<String, String>> out = new ArrayList<>();
    if (h >= 5 && h < 10) {
      out.add(chip(english ? "☀️ Breakfast" : "☀️ 早餐", english ? "breakfast" : "早餐"));
      out.add(chip(english ? "🥚 Egg" : "🥚 鸡蛋", english ? "egg" : "鸡蛋"));
      out.add(chip(english ? "🥣 Porridge" : "🥣 粥", english ? "porridge" : "粥"));
    } else if (h >= 21 || h < 5) {
      out.add(chip(english ? "🍜 Noodles" : "🍜 面", english ? "noodle" : "面"));
      out.add(chip(english ? "🥣 Warm soup" : "🥣 汤", english ? "soup" : "汤"));
    } else if (weekend) {
      out.add(chip(english ? "🍲 Braised" : "🍲 红烧", english ? "braised" : "红烧"));
      out.add(chip(english ? "🥣 Soup" : "🥣 炖汤", english ? "soup" : "汤"));
      out.add(chip(english ? "🥩 Beef" : "🥩 牛肉", english ? "beef" : "牛肉"));
    } else {
      out.add(chip(english ? "⚡ Quick stir-fry" : "⚡ 快手炒菜", english ? "quick" : "快手"));
      out.add(chip(english ? "🍅 Tomato" : "🍅 番茄", english ? "tomato" : "番茄"));
      out.add(chip(english ? "🥣 Home soup" : "🥣 汤", english ? "soup" : "汤"));
    }
    return out;
  }

  public static Map<String, String> chip(String label, String query) {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("label", label);
    m.put("query", query);
    return m;
  }

  private static boolean containsAny(String text, String... needles) {
    if (text == null || text.isEmpty()) return false;
    for (String n : needles) {
      if (text.contains(n)) return true;
    }
    return false;
  }

  private static void addTag(List<RecipeTag> list, String type, String value) {
    boolean exists =
        list.stream()
            .anyMatch(
                t ->
                    type.equals(t.getTagType())
                        && t.getTagValue() != null
                        && t.getTagValue().trim().equalsIgnoreCase(value));
    if (!exists) {
      RecipeTag t = new RecipeTag();
      t.setTagType(type);
      t.setTagValue(value);
      list.add(t);
    }
  }
}
