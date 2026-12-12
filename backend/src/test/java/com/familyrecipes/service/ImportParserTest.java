package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ImportParserTest {
    private final ImportParser parser = new ImportParser();
    private final ObjectMapper json = new ObjectMapper();

    @Test void parsesJsonArrayWithChineseKeysAndTags() {
        var result = parser.parse("a.json", bytes("""
            [{"菜名":"红菇蒸蛋","食材":"蛋、葱","时间":"早餐","属性":"蛋","口味":"清淡","菜系":"闽菜"}]
            """));
        assertEquals("json", result.format());
        var record = result.records().get(0);
        assertEquals("红菇蒸蛋", record.getName());
        assertEquals(2, record.getIngredients().size());
        assertEquals(4, record.getTags().size());
        assertTrue(record.getTags().get("meal_time").contains("早餐"));
        assertTrue(record.getTags().get("dish_type").contains("蛋"));
        assertTrue(record.getTags().get("taste").contains("清淡"));
        assertTrue(record.getTags().get("cuisine").contains("闽菜"));
    }

    @Test void parsesSingleJsonObjectRecipesWrapperAndStringArray() {
        assertEquals("单菜", parser.parse("a.json", bytes("{\"name\":\"单菜\"}")).records().get(0).getName());
        assertEquals("包着的", parser.parse("a.json", bytes("{\"recipes\":[{\"name\":\"包着的\"}]}")).records().get(0).getName());
        var namesOnly = parser.parse("a.json", bytes("[\"红烧肉\",\"清蒸鱼\"]")).records();
        assertEquals(2, namesOnly.size());
        assertEquals("红烧肉", namesOnly.get(0).getName());
        assertEquals("清蒸鱼", namesOnly.get(1).getName());
    }

    @Test void parsesIngredientObjectsAndRestaurantLinks() {
        var result = parser.parse("a.json", bytes("""
            [{
              "name": "水煮鱼",
              "ingredients": [{"name": "草鱼", "amount": "500g"}],
              "restaurant_links": [{"title": "老川办·水煮鱼", "url": "https://dianping.com/shop/123", "notes": "微辣"}]
            }]
            """));
        var record = result.records().get(0);
        assertEquals("草鱼 | 500g", record.getIngredients().get(0));
        assertNotNull(record.getRestaurantLinks());
        assertEquals("老川办·水煮鱼", record.getRestaurantLinks().get(0).title());
        assertEquals("https://dianping.com/shop/123", record.getRestaurantLinks().get(0).url());
    }

    @Test void parsesQuotedCsvWithBomAndCrlf() {
        String csv = "\uFEFF菜名,食材,备注,饭店链接\r\n\"番茄,鸡蛋\",番茄;鸡蛋,\"他,说好吃\",https://meituan.com/dish/1\r\n";
        var result = parser.parse("a.csv", bytes(csv));
        assertEquals("csv", result.format());
        var record = result.records().get(0);
        assertEquals("番茄,鸡蛋", record.getName());
        assertEquals(2, record.getIngredients().size());
        assertEquals("他,说好吃", record.getNotes());
        assertEquals("https://meituan.com/dish/1", record.getRestaurantUrl());
    }

    @Test void parsesPastedTableWithoutHeaderAsPositional() {
        String tsv = "红菇蒸蛋\t蛋\t蛋\t早餐\n炝肉汤\t地瓜粉里脊肉(花菜/小白菜)\t汤\t正餐\n";
        var result = parser.parse("paste.txt", bytes(tsv));
        assertEquals("tsv", result.format());
        var first = result.records().get(0);
        assertEquals("红菇蒸蛋", first.getName());
        assertEquals("蛋", first.getIngredients().get(0));
        assertEquals("蛋", first.getTags().get("dish_type").get(0));
        assertEquals("早餐", first.getTags().get("meal_time").get(0));
        assertEquals(2, result.records().size());
    }

    @Test void plainTextProducesValidRawJsonAndSkipsSingleColumnHeader() throws Exception {
        var result = parser.parse("a.txt", bytes("菜名\n1. 红烧肉\n\n- 炒青菜\n"));
        assertEquals(2, result.records().size());
        assertEquals("红烧肉", result.records().get(0).getName());
        // rawJson must be valid JSON so MySQL CAST(? AS JSON) never fails
        assertNotNull(json.readTree(result.records().get(0).getRawJson()));
        var blank = parser.parse("b.json", bytes("[{\"食材\":\"蛋\"}]")).records();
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
