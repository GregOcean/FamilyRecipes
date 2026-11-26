package com.familyrecipes.ai;

import java.net.URI;
import java.util.Set;

/** One concrete OpenAI-compatible endpoint. toString never exposes the credential. */
public final class AiModelRoute {
    private final String id;
    private final String name;
    private final String url;
    private final String key;
    private final String model;
    private final int timeoutSeconds;
    private final int maxTokens;
    private final String reasoningEffort;
    private final String thinkingType;

    public AiModelRoute(String id, String name, String url, String key, String model,
                        int timeoutSeconds, int maxTokens, String reasoningEffort, String thinkingType) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.url = url == null ? "" : url;
        this.key = key == null ? "" : key;
        this.model = model == null ? "" : model;
        this.timeoutSeconds = Math.max(1, Math.min(timeoutSeconds, 180));
        this.maxTokens = Math.max(1, Math.min(maxTokens, 16384));
        this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort;
        this.thinkingType = thinkingType == null ? "" : thinkingType;
    }

    public static AiModelRoute from(String routeName, AiRoutes.Route route) {
        return new AiModelRoute("env:" + routeName, routeName, route.getUrl(), route.getKey(), route.getModel(),
                route.getTimeoutSeconds(), route.getMaxTokens(), route.getReasoningEffort(), route.getThinkingType());
    }

    public String id() { return id; }
    public String name() { return name; }
    public String url() { return url; }
    public String key() { return key; }
    public String model() { return model; }
    public int timeoutSeconds() { return timeoutSeconds; }
    public int maxTokens() { return maxTokens; }
    public String reasoningEffort() { return reasoningEffort; }
    public String thinkingType() { return thinkingType; }

    public boolean configured() { return !url.isBlank() && !key.isBlank() && !model.isBlank(); }

    public String cacheKey() { return id.isBlank() ? name + "|" + model : id; }

    public void validateEndpoint() {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new IllegalArgumentException("AI endpoint is not a valid URI");
        }
        if (!"https".equals(uri.getScheme())
                && !("http".equals(uri.getScheme())
                && Set.of("127.0.0.1", "localhost", "::1", "[::1]").contains(uri.getHost()))) {
            throw new IllegalArgumentException("AI endpoint must use HTTPS or loopback");
        }
    }

    @Override
    public String toString() {
        return name + " [" + model + "]";
    }
}
