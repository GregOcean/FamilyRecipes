package com.familyrecipes.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Common transport; each business route owns its prompt, validation and authorization. */
@Service
public class ChatCompletionClient {
    private static final Logger log = LoggerFactory.getLogger(ChatCompletionClient.class);
    private static final long RATE_LIMIT_COOLDOWN_MS = Duration.ofMinutes(5).toMillis();
    private static final long TRANSIENT_COOLDOWN_MS = Duration.ofSeconds(60).toMillis();

    private final AiRoutes routes;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();

    public ChatCompletionClient(AiRoutes routes, ObjectMapper json) {
        this.routes = routes;
        this.json = json;
    }

    @FunctionalInterface
    public interface Parser<T> {
        T parse(String content) throws Exception;
    }

    public record TokenUsage(int promptTokens, int completionTokens, int totalTokens, boolean estimated) {
        public static TokenUsage empty() {
            return new TokenUsage(0, 0, 0, true);
        }
    }

    public record RawCompletion(String content, TokenUsage usage) {}
    public record Attempt(String provider, String model, int status, long millis, String error) {}
    public record Completion<T>(T value, String provider, String model, List<Attempt> attempts, TokenUsage usage) {
        public Completion(T value, String provider, String model, List<Attempt> attempts) {
            this(value, provider, model, attempts, TokenUsage.empty());
        }
    }

    public static class AiProviderException extends Exception {
        private final int status;
        private final boolean fallbackAllowed;
        public AiProviderException(int status, String message) {
            super(message);
            this.status = status;
            this.fallbackAllowed = status != 400;
        }
        public int status() { return status; }
        public boolean fallbackAllowed() { return fallbackAllowed; }
    }

    public static class AiUnavailableException extends Exception {
        private final List<Attempt> attempts;
        public AiUnavailableException(List<Attempt> attempts, Throwable cause) {
            super("All configured AI providers failed", cause);
            this.attempts = List.copyOf(attempts);
        }
        public List<Attempt> attempts() { return attempts; }
    }

    /** Existing callers keep the single-route behavior. */
    public String complete(String routeName, List<Map<String, Object>> messages) throws Exception {
        return complete(AiModelRoute.from(routeName, routes.route(routeName)), messages);
    }

    public String complete(AiModelRoute route, List<Map<String, Object>> messages) throws Exception {
        return completeWithUsage(route, messages).content();
    }

    public RawCompletion completeWithUsage(AiModelRoute route, List<Map<String, Object>> messages) throws Exception {
        if (!route.configured()) throw new IllegalStateException("AI route is not configured");
        route.validateEndpoint();
        URI uri = URI.create(route.url());
        var body = new LinkedHashMap<String, Object>();
        body.put("model", route.model());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("temperature", 0);
        body.put("max_tokens", route.maxTokens());
        if (!route.thinkingType().isBlank()) body.put("thinking", Map.of("type", route.thinkingType()));
        if (!route.reasoningEffort().isBlank()) body.put("reasoning_effort", route.reasoningEffort());
        String requestPayload = json.writeValueAsString(body);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(route.timeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + route.key())
                .POST(HttpRequest.BodyPublishers.ofString(requestPayload)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new AiProviderException(response.statusCode(), "AI provider HTTP " + response.statusCode());
        }
        JsonNode root = json.readTree(response.body());
        var choice = root.path("choices").path(0);
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw new IllegalStateException("AI output truncated");
        }
        String result = choice.path("message").path("content").asText();
        if (result.isBlank()) throw new IllegalStateException("Empty AI response");
        TokenUsage usage = extractUsage(root.path("usage"), messages, result);
        return new RawCompletion(result, usage);
    }

    static TokenUsage extractUsage(JsonNode usageNode, List<Map<String, Object>> messages, String output) {
        if (usageNode != null && usageNode.isObject()) {
            int prompt = usageNode.path("prompt_tokens").asInt(0);
            int completion = usageNode.path("completion_tokens").asInt(0);
            int total = usageNode.path("total_tokens").asInt(prompt + completion);
            if (total > 0) {
                if (prompt == 0 && completion > 0) prompt = Math.max(0, total - completion);
                if (completion == 0 && prompt > 0) completion = Math.max(0, total - prompt);
                return new TokenUsage(prompt, completion, total, false);
            }
        }
        int estPrompt = estimateMessagesTokens(messages);
        int estCompletion = estimateTextTokens(output);
        return new TokenUsage(estPrompt, estCompletion, estPrompt + estCompletion, true);
    }

    private static int estimateMessagesTokens(List<Map<String, Object>> messages) {
        if (messages == null) return 0;
        int sum = 0;
        for (Map<String, Object> m : messages) {
            Object content = m.get("content");
            if (content instanceof String s) {
                sum += estimateTextTokens(s) + 4;
            } else if (content instanceof List<?> parts) {
                for (Object part : parts) {
                    if (part instanceof Map<?, ?> map) {
                        Object type = map.get("type");
                        if ("image_url".equals(type)) sum += 765; // typical vision tile token budget
                        else if (map.get("text") != null) sum += estimateTextTokens(map.get("text").toString());
                    }
                }
                sum += 4;
            }
        }
        return Math.max(1, sum);
    }

    static int estimateTextTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        int cjk = 0, ascii = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0x7F) cjk++;
            else ascii++;
        }
        return Math.max(1, (int) Math.ceil(cjk * 1.15 + ascii / 3.8));
    }

    /**
     * Try providers in order. A provider is skipped when cooling down after 429/5xx.
     * HTTP 400 is treated as a request error and is not retried elsewhere.
     */
    public <T> Completion<T> completeChain(List<AiModelRoute> chain, List<Map<String, Object>> messages,
                                           Parser<T> parser) throws Exception {
        if (chain == null || chain.isEmpty()) throw new AiUnavailableException(List.of(), null);
        List<Attempt> attempts = new ArrayList<>();
        Exception last = null;
        for (AiModelRoute route : chain) {
            if (route == null || !route.configured()) continue;
            long now = System.currentTimeMillis();
            Long until = cooldownUntil.get(route.cacheKey());
            if (until != null && until > now) {
                attempts.add(new Attempt(route.name(), route.model(), 0, 0, "cooldown"));
                continue;
            }
            long started = System.currentTimeMillis();
            try {
                RawCompletion raw = completeWithUsage(route, messages);
                T value = parser.parse(raw.content());
                long elapsed = System.currentTimeMillis() - started;
                attempts.add(new Attempt(route.name(), route.model(), 200, elapsed, ""));
                cooldownUntil.remove(route.cacheKey());
                log.info("AI route succeeded provider={} model={} tokens={} ms={} attempts={}",
                        route.name(), route.model(), raw.usage().totalTokens(), elapsed, attempts.size());
                return new Completion<>(value, route.name(), route.model(), List.copyOf(attempts), raw.usage());
            } catch (Exception e) {
                last = e;
                int status = e instanceof AiProviderException p ? p.status() : 0;
                boolean fallback = !(e instanceof AiProviderException p) || p.fallbackAllowed();
                if (status == 429) cooldownUntil.put(route.cacheKey(), now + RATE_LIMIT_COOLDOWN_MS);
                else if (status >= 500 || status == 408 || e instanceof HttpTimeoutException
                        || e instanceof java.io.IOException) {
                    cooldownUntil.put(route.cacheKey(), now + TRANSIENT_COOLDOWN_MS);
                }
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                attempts.add(new Attempt(route.name(), route.model(), status,
                        System.currentTimeMillis() - started, message));
                log.warn("AI route failed provider={} model={} status={} fallback={} ms={} reason={}",
                        route.name(), route.model(), status, fallback,
                        System.currentTimeMillis() - started, message);
                if (!fallback) throw e;
            }
        }
        throw new AiUnavailableException(attempts, last);
    }

    public boolean isCoolingDown(AiModelRoute route) {
        Long until = cooldownUntil.get(route.cacheKey());
        return until != null && until > System.currentTimeMillis();
    }
}
