package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ImportParserTest {
    private final ImportParser parser = new ImportParser();

    @Test void parsesFullFeaturedRecipeJsonWithAllElements() {
        var result = parser.parse("full.json", bytes("""
            {
              "recipes": [
                {
                  "name": "炝肉汤",
                  "notes": "外婆的拿手汤",
                  "cooking_time": 25,
                  "difficulty": 2,
                  "servings": 3,
                  "visibility": "private",
                  "ingredients": [
                    {"name": "猪里脊肉", "amount": "200g", "is_main": true},
                    {"name": "盐", "amount": "少许", "is_main": false}
                  ],
                  "steps": [
                    {"description": "1. 里脊肉切片裹粉"},
                    {"description": "下锅小火煮熟", "duration": 5}
                  ],
                  "tags": {
                    "cuisine": ["闽菜"],
                    "taste": ["咸鲜"],
                    "dish_type": ["汤"],
                    "meal_time": ["晚餐"],
                    "main_ingredient": ["猪肉"],
                    "custom": ["#快手菜"],
                    "special": ["家传"]
                  },
                  "external_recipes": [
                    {"title": "下厨房参考", "url": "https://www.xiachufang.com/recipe/1/", "notes": "少盐"}
                  ],
                  "restaurant_links": [
                    {"title": "老福鼎小吃·炝肉", "url": "https://www.dianping.com/shop/1", "notes": "加醋"}
                  ]
                }
              ]
            }
            """));
        assertEquals("json", result.format());
        var r = result.records().get(0);
        assertEquals("炝肉汤", r.getName());
        assertEquals("外婆的拿手汤", r.getNotes());
        assertEquals(25, r.getCookingTime());
        assertEquals(2, r.getDifficulty());
        assertEquals(3, r.getServings());
        assertEquals("private", r.getVisibility());

        assertEquals(2, r.getIngredients().size());
        assertEquals("猪里脊肉", r.getIngredients().get(0).name());
        assertEquals("200g", r.getIngredients().get(0).amount());
        assertEquals(Boolean.TRUE, r.getIngredients().get(0).isMain());
        assertEquals("盐", r.getIngredients().get(1).name());
        assertEquals("少许", r.getIngredients().get(1).amount());

        assertEquals(2, r.getSteps().size());
        assertEquals("里脊肉切片裹粉", r.getSteps().get(0).description());
        assertNull(r.getSteps().get(0).duration());
        assertEquals("下锅小火煮熟", r.getSteps().get(1).description());
        assertEquals(5, r.getSteps().get(1).duration());

        assertTrue(r.getTags().get("cuisine").contains("闽菜"));
        assertTrue(r.getTags().get("taste").contains("咸鲜"));
        assertTrue(r.getTags().get("main_ingredient").contains("猪肉"));
        assertTrue(r.getTags().get("custom").contains("快手菜"));
        assertTrue(r.getTags().get("special").contains("家传"));

        assertEquals(1, r.getExternalRecipes().size());
        assertEquals("下厨房参考", r.getExternalRecipes().get(0).title());
        assertEquals(1, r.getRestaurantLinks().size());
        assertEquals("老福鼎小吃·炝肉", r.getRestaurantLinks().get(0).title());
    }

    @Test void parsesBomAndMarkdownFencedJsonFromAiOutput() {
        var result = parser.parse("ai.json", bytes("\uFEFF```json\n{\"recipes\":[{\"name\":\"红菇蒸蛋\"}]}\n```"));
        assertEquals("json", result.format());
        assertEquals("红菇蒸蛋", result.records().get(0).getName());
    }

    @Test void parsesSingleJsonObjectRecipesWrapperAndStringArray() {
        assertEquals("单菜", parser.parse("a.json", bytes("{\"name\":\"单菜\"}")).records().get(0).getName());
        assertEquals("包着的", parser.parse("a.json", bytes("{\"recipes\":[{\"name\":\"包着的\"}]}")).records().get(0).getName());
        var namesOnly = parser.parse("a.json", bytes("[\"红烧肉\",\"清蒸鱼\"]")).records();
        assertEquals(2, namesOnly.size());
        assertEquals("红烧肉", namesOnly.get(0).getName());
        assertEquals("清蒸鱼", namesOnly.get(1).getName());
    }

    @Test void rejectsCsvTsvAndPlainTextWithClearJsonMessage() {
        var csvErr = assertThrows(ApiException.class, () -> parser.parse("a.csv", bytes("菜名,食材\n红烧肉,五花肉\n")));
        assertTrue(csvErr.getMessage().contains("JSON"));
        var txtErr = assertThrows(ApiException.class, () -> parser.parse("a.txt", bytes("1. 红烧肉\n2. 炒青菜\n")));
        assertTrue(txtErr.getMessage().contains("JSON"));
        var blank = parser.parse("b.json", bytes("[{\"notes\":\"缺菜名\"}]")).records();
        assertNull(blank.get(0).getName());
    }

    @Test void rejectsEmptyAndTooManyRows() {
        assertThrows(ApiException.class, () -> parser.parse("a.json", bytes("  ")));
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < ImportParser.MAX_ROWS + 1; i++) sb.append(i == 0 ? "" : ",").append("{\"name\":\"菜").append(i).append("\"}");
        sb.append("]");
        assertThrows(ApiException.class, () -> parser.parse("a.json", bytes(sb.toString())));
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
}
