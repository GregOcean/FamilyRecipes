package com.familyrecipes.ai;

import com.familyrecipes.service.ImportParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiUsageAndRecipeAgentTest {
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void extractsProviderTokensComputesCostAndParsesStructuredRecipeFromFreeText() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String aiJsonOutput = """
            {
              "name": "福鼎炝肉汤",
              "notes": "肉片滑嫩，出锅加醋",
              "cooking_time": 20,
              "difficulty": 2,
              "servings": 3,
              "ingredients": [
                {"name": "猪里脊肉", "amount": "250g", "is_main": true},
                {"name": "地瓜粉", "amount": "3勺", "is_main": false}
              ],
              "steps": [
                {"description": "里脊肉切片裹粉"},
                {"description": "水开转小火煮熟", "duration": 5}
              ],
              "tags": {
                "cuisine": ["闽菜"],
                "taste": ["咸鲜"],
                "dish_type": ["汤"]
              },
              "external_recipes": [
                {"title": "下厨房做法", "url": "https://www.xiachufang.com/recipe/100/", "notes": "参考火候"}
              ],
              "restaurant_links": [
                {"title": "老福鼎小吃·炝肉", "url": "https://www.dianping.com/shop/123", "notes": "微辣加醋"}
              ]
            }
            """;
        ObjectMapper mapper = new ObjectMapper();
        String httpPayload = mapper.writeValueAsString(java.util.Map.of(
                "choices", List.of(java.util.Map.of(
                        "finish_reason", "stop",
                        "message", java.util.Map.of("content", aiJsonOutput))),
                "usage", java.util.Map.of(
                        "prompt_tokens", 1000,
                        "completion_tokens", 500,
                        "total_tokens", 1500)
        ));
        server.createContext("/v1/chat/completions", ex -> {
            byte[] bytes = httpPayload.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();

        AiRoutes routes = new AiRoutes();
        AiRoutes.Route r = routes.route(AiRoutes.RECIPE_TEXT);
        r.setUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions");
        r.setKey("sk-test");
        r.setModel("deepseek-chat"); // default rate: 2.00 in / 8.00 out CNY per 1M tokens
        r.setTimeoutSeconds(10);
        r.setMaxTokens(2048);

        JdbcTemplate db = Mockito.mock(JdbcTemplate.class);
        AiProviderStore store = Mockito.mock(AiProviderStore.class);
        when(store.chain(AiRoutes.RECIPE_TEXT)).thenReturn(List.of(AiModelRoute.from(AiRoutes.RECIPE_TEXT, r)));
        when(store.list("")).thenReturn(List.of());

        AiUsageService usageService = new AiUsageService(db, store);
        ChatCompletionClient client = new ChatCompletionClient(routes, mapper);
        RecipeAgentService agent = new RecipeAgentService(client, store, routes, new ImportParser(), usageService);

        RecipeAgentService.ParsedRecipeDraft draft = agent.parseFromText(42L,
                "外婆教的福鼎炝肉汤：里脊半斤裹地瓜粉煮5分钟，下厨房 https://www.xiachufang.com/recipe/100/ ，店里吃 https://www.dianping.com/shop/123");

        assertEquals("福鼎炝肉汤", draft.name());
        assertEquals(20, draft.cookingTime());
        assertEquals(2, draft.ingredients().size());
        assertEquals(2, draft.steps().size());
        assertEquals(5, draft.steps().get(1).duration());
        assertEquals(1, draft.externalRecipes().size());
        assertEquals(1, draft.restaurantLinks().size());

        assertNotNull(draft.usage());
        assertEquals(1000, draft.usage().promptTokens());
        assertEquals(500, draft.usage().completionTokens());
        assertEquals(1500, draft.usage().totalTokens());
        // 1000 * 2.0 / 1M + 500 * 8.0 / 1M = 0.002 + 0.004 = 0.006000 CNY
        assertEquals(new BigDecimal("0.006000"), draft.usage().estimatedCost());
        verify(db).update(contains("INSERT INTO ai_usage_log"), eq(42L), eq("recipe_agent"),
                eq("recipe_text"), anyString(), eq("deepseek-chat"),
                eq(1000), eq(500), eq(1500), eq(new BigDecimal("0.006000")), anyInt());
    }

    @Test
    void enforcesDailyFreeCallVisionAndTokenCaps() {
        JdbcTemplate db = Mockito.mock(JdbcTemplate.class);
        AiUsageService svc = new AiUsageService(db, null);
        svc.configureDailyQuota(8, 3, 50_000);

        // 1 次小票拍图 + 2 次菜谱录入（共 3 次 / 7500 tokens）远低于硬上限，正常放行
        when(db.queryForMap(contains("today_calls"), eq(7L), any()))
                .thenReturn(java.util.Map.of("today_calls", 3L, "today_vision_calls", 1L, "today_tokens", 7_500L));
        assertDoesNotThrow(() -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECEIPT_VISION));
        assertDoesNotThrow(() -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECIPE_AGENT));

        // 拍图已满 3 次：拦截新的视觉拍图，但仍允许文字菜谱整理
        when(db.queryForMap(contains("today_calls"), eq(7L), any()))
                .thenReturn(java.util.Map.of("today_calls", 5L, "today_vision_calls", 3L, "today_tokens", 14_000L));
        var visionEx = assertThrows(com.familyrecipes.common.ApiException.class,
                () -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECEIPT_VISION));
        assertEquals(429, visionEx.getStatus());
        assertDoesNotThrow(() -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECIPE_AGENT));

        // 总调用满 8 次：全部拦截
        when(db.queryForMap(contains("today_calls"), eq(7L), any()))
                .thenReturn(java.util.Map.of("today_calls", 8L, "today_vision_calls", 2L, "today_tokens", 20_000L));
        var callEx = assertThrows(com.familyrecipes.common.ApiException.class,
                () -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECIPE_AGENT));
        assertEquals(429, callEx.getStatus());

        // Token 达 50,000 上限：同样拦截
        when(db.queryForMap(contains("today_calls"), eq(7L), any()))
                .thenReturn(java.util.Map.of("today_calls", 4L, "today_vision_calls", 1L, "today_tokens", 50_100L));
        var tokenEx = assertThrows(com.familyrecipes.common.ApiException.class,
                () -> svc.checkDailyQuota(7L, AiUsageService.FEATURE_RECIPE_AGENT));
        assertEquals(429, tokenEx.getStatus());
    }
}
