package com.familyrecipes.ai;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiProviderStoreChainTest {
    private AiProvider provider(long id, String route, boolean enabled) {
        return new AiProvider(id, route, "p" + id, "https://example.com/v1/chat/completions", "sk-" + id,
                "model-" + id, enabled, (int) id, 45, 4096, "low", "disabled");
    }

    @SuppressWarnings("unchecked")
    private AiProviderStore store(List<AiProvider> primary, List<AiProvider> fallback) {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.query(anyString(), any(RowMapper.class), eq(AiRoutes.RECEIPT_TEXT))).thenReturn(primary);
        when(db.query(anyString(), any(RowMapper.class), eq(AiRoutes.RECEIPT_TEXT_FALLBACK))).thenReturn(fallback);
        AiRoutes routes = new AiRoutes();
        AiRoutes.Route envPrimary = new AiRoutes.Route();
        envPrimary.setUrl("https://env.example/v1/chat/completions");
        envPrimary.setKey("env-key");
        envPrimary.setModel("env-primary");
        routes.getRoutes().put(AiRoutes.RECEIPT_TEXT, envPrimary);
        AiRoutes.Route envFallback = new AiRoutes.Route();
        envFallback.setUrl("https://env.example/v1/chat/completions");
        envFallback.setKey("env-key");
        envFallback.setModel("env-fallback");
        routes.getRoutes().put(AiRoutes.RECEIPT_TEXT_FALLBACK, envFallback);
        return new AiProviderStore(db, routes, new AiSecretCipher("test-secret-long-enough-for-aes"));
    }

    @Test void keepsDbFallbackAfterDbPrimary() {
        var chain = store(List.of(provider(1, AiRoutes.RECEIPT_TEXT, true)),
                List.of(provider(2, AiRoutes.RECEIPT_TEXT_FALLBACK, true)))
                .chain(AiRoutes.RECEIPT_TEXT);
        assertEquals(List.of("db:1", "db:2"), chain.stream().map(AiModelRoute::cacheKey).toList());
    }

    @Test void skipsDisabledPrimaryButKeepsFallback() {
        var chain = store(List.of(provider(1, AiRoutes.RECEIPT_TEXT, false)),
                List.of(provider(2, AiRoutes.RECEIPT_TEXT_FALLBACK, true)))
                .chain(AiRoutes.RECEIPT_TEXT);
        assertEquals(List.of("db:2"), chain.stream().map(AiModelRoute::cacheKey).toList());
    }

    @Test void allDisabledMeansEmpty() {
        var chain = store(List.of(provider(1, AiRoutes.RECEIPT_TEXT, false)),
                List.of(provider(2, AiRoutes.RECEIPT_TEXT_FALLBACK, false)))
                .chain(AiRoutes.RECEIPT_TEXT);
        assertTrue(chain.isEmpty());
    }

    @Test void missingFallbackRowsUsesEnvFallback() {
        var chain = store(List.of(provider(1, AiRoutes.RECEIPT_TEXT, true)), List.of())
                .chain(AiRoutes.RECEIPT_TEXT);
        assertEquals(List.of("db:1", "env:env-fallback"), chain.stream().map(AiModelRoute::cacheKey).toList());
    }
}
