package com.familyrecipes.entity;

import java.time.LocalDate;
import java.util.List;
import lombok.Data;

@Data
public class MealArrangement {
  private Long id, ownerId, kitchenId, sourceId;
  private String kind, title, meal;
  private LocalDate mealDate;
  private Integer revision;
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
  }

  @Data
  public static class Shopping {
    private String name;
    private boolean done;
  }
}
