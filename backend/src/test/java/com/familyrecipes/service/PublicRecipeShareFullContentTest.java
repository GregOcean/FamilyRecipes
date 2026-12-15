package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.familyrecipes.entity.CookingStep;
import com.familyrecipes.entity.ExternalRecipe;
import com.familyrecipes.entity.Ingredient;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.entity.RecipeImage;
import com.familyrecipes.entity.RecipeIngredient;
import com.familyrecipes.entity.RecipeTag;
import com.familyrecipes.entity.RestaurantLink;
import java.util.List;
import org.junit.jupiter.api.Test;

class PublicRecipeShareFullContentTest {

  @Test
  void activeShareSnapshotAndRenderedPageIncludeShopLinksTutorialsNotesTagsAndGallery() {
    Recipe recipe = new Recipe();
    recipe.setName("招牌沸腾水煮鱼");
    recipe.setSourceRecipeName("老妈水煮鱼");
    recipe.setDescription("秘诀是热油分两次泼，花椒先炸出香味再下干辣椒。");
    recipe.setCoverImage("https://api.familyrecipes.live/api/upload/files/cover.jpg");
    recipe.setCookingTime(25);
    recipe.setDifficulty(3);
    recipe.setServings(4);

    RecipeTag tag1 = new RecipeTag();
    tag1.setTagValue("川菜");
    RecipeTag tag2 = new RecipeTag();
    tag2.setTagValue("麻辣");
    recipe.setTags(List.of(tag1, tag2));

    Ingredient fish = new Ingredient();
    fish.setName("黑鱼片");
    RecipeIngredient ri = new RecipeIngredient();
    ri.setIngredient(fish);
    ri.setAmount("500g");
    recipe.setIngredients(List.of(ri));

    CookingStep step = new CookingStep();
    step.setStepNumber(1);
    step.setDescription("鱼片加蛋清淀粉抓匀腌制");
    step.setDuration(10);
    step.setImage("https://api.familyrecipes.live/api/upload/files/step1.jpg");
    recipe.setSteps(List.of(step));

    RecipeImage coverDup = new RecipeImage();
    coverDup.setUrl("https://api.familyrecipes.live/api/upload/files/cover.jpg");
    RecipeImage extraImg = new RecipeImage();
    extraImg.setUrl("https://api.familyrecipes.live/api/upload/files/extra1.jpg");
    extraImg.setCaption("出锅撒葱花特写");
    recipe.setImages(List.of(coverDup, extraImg));

    ExternalRecipe tutorial = new ExternalRecipe();
    tutorial.setTitle("大厨水煮鱼视频教程");
    tutorial.setUrl("https://www.bilibili.com/video/BV1xx411c7mD");
    tutorial.setNotes("看前3分钟片鱼刀法即可");
    recipe.setExternalRecipes(List.of(tutorial));

    RestaurantLink shop = new RestaurantLink();
    shop.setTitle("川味小馆 · 沸腾黑鱼（总店）");
    shop.setUrl("https://m.dianping.com/shopshare/k123456");
    shop.setNotes("外卖备注微辣少油，加一份宽粉");
    recipe.setRestaurantLinks(List.of(shop));

    RecipeShareService shareService = new RecipeShareService();
    RecipeShareService.Snapshot snap = shareService.snapshot(recipe);

    assertEquals(2, snap.schemaVersion);
    assertEquals(List.of("川菜", "麻辣"), snap.tags);
    assertEquals(1, snap.images.size());
    assertEquals("出锅撒葱花特写", snap.images.get(0).caption);
    assertEquals(1, snap.externalLinks.size());
    assertEquals("哔哩哔哩", snap.externalLinks.get(0).source);
    assertEquals(1, snap.restaurantLinks.size());
    assertEquals("川味小馆 · 沸腾黑鱼（总店）", snap.restaurantLinks.get(0).title);
    assertEquals("大众点评", snap.restaurantLinks.get(0).source);

    String token = "0123456789abcdef0123456789abcdef";
    RecipeShareService.PublicView view = new RecipeShareService.PublicView();
    view.name = snap.name;
    view.sourceRecipeName = snap.sourceRecipeName;
    view.description = snap.description;
    view.coverUrl = "/api/public/recipes/" + token + "/cover";
    view.cookingTime = snap.cookingTime;
    view.difficulty = snap.difficulty;
    view.servings = snap.servings;
    view.tags = snap.tags;
    view.ingredients = snap.ingredients;
    view.steps =
        List.of(
            new RecipeShareService.StepLine(
                1,
                snap.steps.get(0).description,
                "/api/public/recipes/" + token + "/steps/1",
                snap.steps.get(0).duration));
    view.images =
        List.of(
            new RecipeShareService.GalleryImage(
                "/api/public/recipes/" + token + "/images/0",
                snap.images.get(0).caption));
    view.externalLinks = snap.externalLinks;
    view.restaurantLinks = snap.restaurantLinks;

    PublicRecipePageRenderer renderer = new PublicRecipePageRenderer();
    String html = renderer.render(view, token, "zh", "https://familyrecipes.live");

    // 简介心得在有食材与步骤时也必须完整展示
    assertTrue(html.contains("秘诀是热油分两次泼"));
    // 改编来源、标签、步骤倒计时、额外图片与图注均展示
    assertTrue(html.contains("改编自：老妈水煮鱼"));
    assertTrue(html.contains("#川菜"));
    assertTrue(html.contains("⏱ 10 分钟"));
    assertTrue(html.contains("/api/public/recipes/" + token + "/images/0"));
    assertTrue(html.contains("出锅撒葱花特写"));
    // 参考做法链接与店铺/饭店/外卖链接全部完整展示
    assertTrue(html.contains("大厨水煮鱼视频教程"));
    assertTrue(html.contains("https://www.bilibili.com/video/BV1xx411c7mD"));
    assertTrue(html.contains("店铺 / 饭店 / 外卖链接"));
    assertTrue(html.contains("川味小馆 · 沸腾黑鱼（总店）"));
    assertTrue(html.contains("https://m.dianping.com/shopshare/k123456"));
    assertTrue(html.contains("外卖备注微辣少油，加一份宽粉"));
  }
}
