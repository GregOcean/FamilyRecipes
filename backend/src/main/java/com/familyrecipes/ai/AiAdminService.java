package com.familyrecipes.ai;

import com.familyrecipes.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin-facing view; never exposes decrypted credentials. */
@Service
public class AiAdminService {
    private final AiProviderStore providers;
    private final ChatCompletionClient client;
    private AiUsageService usageService;

    public AiAdminService(AiProviderStore providers, ChatCompletionClient client) {
        this.providers = providers;
        this.client = client;
    }

    @Autowired(required = false)
    public void setUsageService(AiUsageService usageService) {
        this.usageService = usageService;
    }

    public List<Map<String, Object>> list(String route) {
        return providers.list(route).stream().map(this::view).toList();
    }

    public Map<String, Object> save(AiProviderStore.Input input) {
        return view(providers.save(input));
    }

    public Map<String, Object> toggle(long id, Boolean enabled) {
        return view(providers.toggle(id, enabled));
    }

    public void move(long id, String direction) {
        providers.move(id, direction);
    }

    public Map<String, Object> usageOverview(int days) {
        if (usageService == null) return Map.of("days", days, "by_user", List.of(), "by_feature", List.of());
        return usageService.adminOverview(days);
    }

    public Map<String, Object> test(long id) {
        AiProvider provider = providers.get(id);
        AiModelRoute route = provider.toRoute();
        if (!route.configured()) throw new ApiException(400, "该模型尚未配置密钥");
        AiModelRoute probe = new AiModelRoute(route.id(), route.name(), route.url(), route.key(), route.model(),
                route.timeoutSeconds(), 8, route.reasoningEffort(), route.thinkingType());
        long started = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("model", route.model());
        try {
            client.complete(probe, List.of(Map.of("role", "user", "content", "只返回 []，不要其他内容")));
            result.put("ok", true);
            result.put("latency_ms", System.currentTimeMillis() - started);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("latency_ms", System.currentTimeMillis() - started);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }

    private Map<String, Object> view(AiProvider p) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", p.id());
        out.put("route", p.route());
        out.put("name", p.name());
        out.put("url", p.url());
        out.put("model", p.model());
        out.put("enabled", p.enabled());
        out.put("sort_order", p.sortOrder());
        out.put("timeout_seconds", p.timeoutSeconds());
        out.put("max_tokens", p.maxTokens());
        out.put("reasoning_effort", p.reasoningEffort());
        out.put("thinking_type", p.thinkingType());
        out.put("input_price_per_million", p.inputPricePerMillion());
        out.put("output_price_per_million", p.outputPricePerMillion());
        out.put("configured", p.configured());
        out.put("has_key", !p.key().isBlank());
        out.put("key_hint", p.keyHint());
        out.put("cooling_down", client.isCoolingDown(p.toRoute()));
        return out;
    }
}
