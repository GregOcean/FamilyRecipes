package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.*;

import com.familyrecipes.entity.MealArrangement;
import java.util.List;
import org.junit.jupiter.api.Test;

class CollaborativeMealServiceTest {

  @Test
  void concurrentAdditiveMergePreservesExistingDishesAndStampsNewOrderer() {
    var momDish = new MealArrangement.Dish();
    momDish.setName("番茄炖牛腩");
    momDish.setRecipeId(101L);
    momDish.setAddedBy(1L);
    momDish.setAddedByName("妈妈");
    momDish.setCooked(true);

    var dadIncoming = new MealArrangement.Dish();
    dadIncoming.setName("清炒菜心");

    List<MealArrangement.Dish> merged =
        MealService.mergeDishLists(
            List.of(momDish), List.of(dadIncoming), 2L, "爸爸", true, true);

    assertEquals(2, merged.size());
    assertEquals("番茄炖牛腩", merged.get(0).getName());
    assertEquals("妈妈", merged.get(0).getAddedByName());
    assertTrue(merged.get(0).isCooked());

    assertEquals("清炒菜心", merged.get(1).getName());
    assertEquals(2L, merged.get(1).getAddedBy());
    assertEquals("爸爸", merged.get(1).getAddedByName());
    assertTrue(merged.get(1).isAddedAfterPrep(), "备菜且已有采购单后追加的新菜应标记待补食材");
  }

  @Test
  void freshEditAllowsRemovalAndClearsAddedAfterPrepOnceIngredientsFilled() {
    var d1 = new MealArrangement.Dish();
    d1.setName("可乐鸡翅");
    d1.setAddedBy(3L);
    d1.setAddedByName("果果");
    d1.setAddedAfterPrep(true);

    var d2 = new MealArrangement.Dish();
    d2.setName("米饭");
    d2.setAddedBy(1L);
    d2.setAddedByName("妈妈");

    // 爸爸在最新 revision 下移除了“米饭”，并给“可乐鸡翅”补齐了采购食材
    var editedWing = new MealArrangement.Dish();
    editedWing.setName("可乐鸡翅");
    editedWing.setIngredients(List.of("鸡中翅 500g", "可乐 1罐"));

    List<MealArrangement.Dish> updated =
        MealService.mergeDishLists(
            List.of(d1, d2), List.of(editedWing), 2L, "爸爸", false, true);

    assertEquals(1, updated.size());
    assertEquals("可乐鸡翅", updated.get(0).getName());
    assertEquals(3L, updated.get(0).getAddedBy(), "保留原点菜人果果");
    assertEquals("果果", updated.get(0).getAddedByName());
    assertFalse(updated.get(0).isAddedAfterPrep(), "补齐食材后应自动清除待补料标记");
  }

  @Test
  void canonicalSlotUnifiesLegacySnackWithLatenight() {
    assertEquals("夜宵", MealService.canonicalSlot("加餐"));
    assertEquals("夜宵", MealService.canonicalSlot("夜宵"));
    assertEquals("晚餐", MealService.canonicalSlot(" 晚餐 "));
  }
}
