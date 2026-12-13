package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.*;

import com.familyrecipes.entity.CookingStep;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.entity.RecipeTag;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecipeSmartHelperTest {

  @Test
  void distinguishesPantryStaplesFromFreshMainIngredients() {
    assertTrue(RecipeSmartHelper.isPantryStaple("生抽"));
    assertTrue(RecipeSmartHelper.isPantryStaple("小葱"));
    assertTrue(RecipeSmartHelper.isPantryStaple("食用油"));
    assertFalse(RecipeSmartHelper.isPantryStaple("牛腩"));
    assertFalse(RecipeSmartHelper.isPantryStaple("西蓝花"));
    assertFalse(RecipeSmartHelper.isPantryStaple("虾仁"));
  }

  @Test
  void silentlyInfersMissingTagsFromDishNameWithoutOverwritingExplicitTags() {
    Recipe r = new Recipe();
    r.setName("番茄炒鸡蛋");
    CookingStep s1 = new CookingStep();
    s1.setDescription("鸡蛋打散下锅滑熟，加入番茄翻炒出汁");
    List<RecipeTag> enriched = RecipeSmartHelper.enrichTags(r, List.of(), List.of(), List.of(s1));

    assertTrue(enriched.stream().anyMatch(t -> "main_ingredient".equals(t.getTagType()) && "鸡蛋".equals(t.getTagValue())));
    assertTrue(enriched.stream().anyMatch(t -> "custom".equals(t.getTagType()) && "快手".equals(t.getTagValue())));
  }

  @Test
  void extractsFoodKeywordsFromKitchenBulletinBoard() {
    List<String> words = RecipeSmartHelper.extractMemoFoodKeywords("记得买菜\n记得泡香菇\n周六炖牛腩");
    assertTrue(words.contains("香菇"));
    assertTrue(words.contains("牛腩"));
  }
}
