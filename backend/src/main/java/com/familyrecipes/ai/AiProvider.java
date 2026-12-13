package com.familyrecipes.ai;

import java.math.BigDecimal;

/** Database-backed provider row. The secret is decrypted only on the server. */
public final class AiProvider {
    private final long id;
    private final String route;
    private final String name;
    private final String url;
    private final String key;
    private final String model;
    private final boolean enabled;
    private final int sortOrder;
    private final int timeoutSeconds;
    private final int maxTokens;
    private final String reasoningEffort;
    private final String thinkingType;
    private final BigDecimal inputPricePerMillion;
    private final BigDecimal outputPricePerMillion;

    public AiProvider(long id, String route, String name, String url, String key, String model,
                      boolean enabled, int sortOrder, int timeoutSeconds, int maxTokens,
                      String reasoningEffort, String thinkingType) {
        this(id, route, name, url, key, model, enabled, sortOrder, timeoutSeconds, maxTokens,
                reasoningEffort, thinkingType, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public AiProvider(long id, String route, String name, String url, String key, String model,
                      boolean enabled, int sortOrder, int timeoutSeconds, int maxTokens,
                      String reasoningEffort, String thinkingType,
                      BigDecimal inputPricePerMillion, BigDecimal outputPricePerMillion) {
        this.id = id;
        this.route = route == null ? "" : route;
        this.name = name == null ? "" : name;
        this.url = url == null ? "" : url;
        this.key = key == null ? "" : key;
        this.model = model == null ? "" : model;
        this.enabled = enabled;
        this.sortOrder = sortOrder;
        this.timeoutSeconds = timeoutSeconds;
        this.maxTokens = maxTokens;
        this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort;
        this.thinkingType = thinkingType == null ? "" : thinkingType;
        this.inputPricePerMillion = inputPricePerMillion == null ? BigDecimal.ZERO : inputPricePerMillion;
        this.outputPricePerMillion = outputPricePerMillion == null ? BigDecimal.ZERO : outputPricePerMillion;
    }

    public AiModelRoute toRoute() {
        return new AiModelRoute("db:" + id, name, url, key, model, timeoutSeconds, maxTokens,
                reasoningEffort, thinkingType);
    }

    public long id() { return id; }
    public String route() { return route; }
    public String name() { return name; }
    public String url() { return url; }
    public String key() { return key; }
    public String model() { return model; }
    public boolean enabled() { return enabled; }
    public int sortOrder() { return sortOrder; }
    public int timeoutSeconds() { return timeoutSeconds; }
    public int maxTokens() { return maxTokens; }
    public String reasoningEffort() { return reasoningEffort; }
    public String thinkingType() { return thinkingType; }
    public BigDecimal inputPricePerMillion() { return inputPricePerMillion; }
    public BigDecimal outputPricePerMillion() { return outputPricePerMillion; }
    public boolean configured() { return !url.isBlank() && !key.isBlank() && !model.isBlank(); }

    public String keyHint() {
        if (key.isBlank()) return "";
        return key.length() <= 4 ? "····" : "····" + key.substring(key.length() - 4);
    }

    @Override
    public String toString() {
        return name + " [" + model + "]";
    }
}
