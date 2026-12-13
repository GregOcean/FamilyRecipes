package com.familyrecipes.entity;

import java.time.LocalDate;
import java.util.List;
import lombok.Data;

@Data
public class MealArrangement {
  private Long id, ownerId, kitchenId, sourceId, responderId;
  private String kind, title, meal, inkColor, responderName;
  private LocalDate mealDate;
  private Integer revision;
  private Boolean personalKitchen;
  /** 为 true 时强制采用仅追加/合并模式（不移除他人已有菜品）。 */
  private Boolean mergeOnly;
  private List<Dish> dishes;
  private List<Shopping> shopping;

  @Data
  public static class Dish {
    private Long recipeId;
    private String name;
    /** 这道菜需要采购的食材，用于“菜 → 所需食材”的备菜结构。 */
    private List<String> ingredients;
    /** 是否已经做完这道菜，用于回写点菜记录。 */
    private boolean cooked;
    private java.time.Instant cookedAt;
    /** 点这道菜的成员 ID 与显示名。 */
    private Long addedBy;
    private String addedByName;
    /** 进入备菜且已有采购单后才半途新加的菜，提示备菜人核对补料。 */
    private boolean addedAfterPrep;
  }

  @Data
  public static class Shopping {
    private String name;
    private boolean done;
  }
}
