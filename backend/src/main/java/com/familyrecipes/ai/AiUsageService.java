package com.familyrecipes.ai;

import com.familyrecipes.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * 用户级 AI Agent Token 消耗与估算费用账本 + 每日免费额度硬上限守护：
 * 按用户、功能场景（菜谱整理、小票文字、拍照识别、群聊翻译等）和模型记录每次调用，支撑成本控制与后续按量计费。
 */
@Service
public class AiUsageService {
    private static final Logger log = LoggerFactory.getLogger(AiUsageService.class);
    private static final BigDecimal ONE_MILLION = new BigDecimal("1000000");
    private static final ZoneId QUOTA_ZONE = ZoneId.of("Asia/Shanghai");

    public static final String FEATURE_RECIPE_AGENT = "recipe_agent";
    public static final String FEATURE_RECEIPT_TEXT = "receipt_text";
    public static final String FEATURE_RECEIPT_VISION = "receipt_vision";
    public static final String FEATURE_ITEM_VISION = "item_vision";
    public static final String FEATURE_CHAT_TRANSLATE = "chat_translate";

    private final JdbcTemplate db;
    private final AiProviderStore providers;

    @Value("${app.ai.quota.daily-calls:8}")
    private int dailyCallLimit = 8;

    @Value("${app.ai.quota.daily-vision-calls:3}")
    private int dailyVisionCallLimit = 3;

    @Value("${app.ai.quota.daily-tokens:50000}")
    private int dailyTokenLimit = 50_000;

    public AiUsageService(JdbcTemplate db, AiProviderStore providers) {
        this.db = db;
        this.providers = providers;
    }

    public void configureDailyQuota(int dailyCalls, int dailyVisionCalls, int dailyTokens) {
        this.dailyCallLimit = dailyCalls;
        this.dailyVisionCallLimit = dailyVisionCalls;
        this.dailyTokenLimit = dailyTokens;
    }

    /**
     * 调用大模型前检查当日免费硬上限（北京时间自然日 00:00 重置）：
     * 默认每日最多 8 次调用（其中视觉拍图最多 3 次）或 50,000 Tokens，足够满足日常至少 1~3 次小票扫码 + 2~5 次 AI 菜谱录入。
     */
    public void checkDailyQuota(Long userId, String feature) {
        if (userId == null || dailyCallLimit <= 0) return;
        Timestamp startOfDay = Timestamp.valueOf(LocalDate.now(QUOTA_ZONE).atStartOfDay());
        Map<String, Object> row = db.queryForMap("""
            SELECT COUNT(*) AS today_calls,
                   COALESCE(SUM(CASE WHEN feature IN ('receipt_vision','item_vision') THEN 1 ELSE 0 END), 0) AS today_vision_calls,
                   COALESCE(SUM(total_tokens), 0) AS today_tokens
            FROM ai_usage_log
            WHERE user_id = ? AND created_at >= ?""", userId, startOfDay);
        if (row == null || row.isEmpty()) return;

        long calls = toLong(row.get("today_calls"));
        long visionCalls = toLong(row.get("today_vision_calls"));
        long tokens = toLong(row.get("today_tokens"));
        boolean isVision = FEATURE_RECEIPT_VISION.equals(feature) || FEATURE_ITEM_VISION.equals(feature);

        if (isVision && dailyVisionCallLimit > 0 && visionCalls >= dailyVisionCallLimit) {
            throw new ApiException(429,
                "今日免费拍图识别额度已用完（每日最多 " + dailyVisionCallLimit + " 次），明日 00:00 自动恢复；仍可手动录入"
                + " / Daily free photo-scan quota reached (" + dailyVisionCallLimit + "/day); resets at midnight");
        }
        if (calls >= dailyCallLimit || (dailyTokenLimit > 0 && tokens >= dailyTokenLimit)) {
            throw new ApiException(429,
                "今日免费 AI 额度已用完（每日上限 " + dailyCallLimit + " 次或 " + (dailyTokenLimit / 1000) + "k Tokens），明日 00:00 自动恢复；仍可手动录入"
                + " / Daily free AI quota reached (" + dailyCallLimit + " calls or " + (dailyTokenLimit / 1000) + "k tokens/day); resets at midnight");
        }
    }

    private static long toLong(Object val) {
        return val instanceof Number n ? n.longValue() : 0L;
    }

    public record Rate(BigDecimal inputPerMillion, BigDecimal outputPerMillion) {}

    public record RecordedCall(int promptTokens, int completionTokens, int totalTokens,
                               BigDecimal estimatedCost, String currency, String model) {}

    public RecordedCall record(Long userId, String feature, String route, String providerName,
                               String model, ChatCompletionClient.TokenUsage usage, long latencyMs) {
        ChatCompletionClient.TokenUsage u = usage == null ? ChatCompletionClient.TokenUsage.empty() : usage;
        Rate rate = resolveRate(providerName, model);
        BigDecimal inCost = rate.inputPerMillion()
                .multiply(BigDecimal.valueOf(Math.max(0, u.promptTokens())))
                .divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        BigDecimal outCost = rate.outputPerMillion()
                .multiply(BigDecimal.valueOf(Math.max(0, u.completionTokens())))
                .divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        BigDecimal cost = inCost.add(outCost).setScale(6, RoundingMode.HALF_UP);
        try {
            db.update("""
                INSERT INTO ai_usage_log(user_id,feature,route,provider_name,model,
                    prompt_tokens,completion_tokens,total_tokens,estimated_cost,currency,latency_ms,status)
                VALUES(?,?,?,?,?,?,?,?,?,'CNY',?,'ok')""",
                userId,
                truncate(feature, 40),
                truncate(route == null ? "" : route, 40),
                truncate(providerName == null ? "" : providerName, 80),
                truncate(model == null ? "" : model, 100),
                Math.max(0, u.promptTokens()),
                Math.max(0, u.completionTokens()),
                Math.max(0, u.totalTokens()),
                cost,
                (int) Math.min(Integer.MAX_VALUE, Math.max(0L, latencyMs)));
        } catch (Exception e) {
            log.warn("Failed to persist AI usage log user={} feature={}: {}", userId, feature, e.getMessage());
        }
        return new RecordedCall(u.promptTokens(), u.completionTokens(), u.totalTokens(), cost, "CNY", model);
    }

    /** 优先使用后台为该供应商配置的单价；未配置（为0）时按常见商用模型公开参考价估算（元/百万Tokens）。 */
    public Rate resolveRate(String providerName, String model) {
        if (providers != null) {
            try {
                for (AiProvider p : providers.list("")) {
                    boolean sameProvider = providerName != null && providerName.equalsIgnoreCase(p.name());
                    boolean sameModel = model != null && model.equalsIgnoreCase(p.model());
                    if ((sameProvider && sameModel) || sameModel) {
                        if (p.inputPricePerMillion().compareTo(BigDecimal.ZERO) > 0
                                || p.outputPricePerMillion().compareTo(BigDecimal.ZERO) > 0) {
                            return new Rate(p.inputPricePerMillion(), p.outputPricePerMillion());
                        }
                    }
                }
            } catch (Exception ignored) { }
        }
        return defaultRateForModel(model);
    }

    public static Rate defaultRateForModel(String model) {
        String m = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        if (m.contains("glm-4.7-flash") || m.contains("glm-4-flash") || m.contains("glm-4.6v-flash") || m.contains("glm-4v-flash")) {
            // 免费或超低价 Flash 档，默认按 0.10 / 0.10 元/百万 tokens 计成本参考（可在后台改为 0 或实际合同价）
            return new Rate(new BigDecimal("0.10"), new BigDecimal("0.10"));
        }
        if (m.contains("glm-5") || m.contains("glm-4-air") || m.contains("qwen-plus") || m.contains("doubao")) {
            return new Rate(new BigDecimal("0.80"), new BigDecimal("2.00"));
        }
        if (m.contains("deepseek-reasoner") || m.contains("r1")) {
            return new Rate(new BigDecimal("4.00"), new BigDecimal("16.00"));
        }
        if (m.contains("deepseek")) {
            return new Rate(new BigDecimal("2.00"), new BigDecimal("8.00"));
        }
        if (m.contains("kimi") || m.contains("moonshot")) {
            return new Rate(new BigDecimal("4.00"), new BigDecimal("12.00"));
        }
        if (m.contains("gpt-4o-mini") || m.contains("gemini-2.0-flash") || m.contains("gemini-1.5-flash")) {
            return new Rate(new BigDecimal("1.10"), new BigDecimal("4.40"));
        }
        if (m.contains("gpt-4") || m.contains("claude-3-5-sonnet") || m.contains("claude-3-7")) {
            return new Rate(new BigDecimal("20.00"), new BigDecimal("80.00"));
        }
        return new Rate(new BigDecimal("1.00"), new BigDecimal("3.00"));
    }

    public Map<String, Object> myUsage(Long userId) {
        Map<String, Object> totals = db.queryForMap("""
            SELECT COUNT(*) AS total_calls,
                   COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                   COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                   COALESCE(SUM(total_tokens), 0) AS total_tokens,
                   COALESCE(SUM(estimated_cost), 0) AS total_cost,
                   COALESCE(SUM(CASE WHEN created_at >= DATE_FORMAT(NOW(), '%Y-%m-01') THEN total_tokens ELSE 0 END), 0) AS month_tokens,
                   COALESCE(SUM(CASE WHEN created_at >= DATE_FORMAT(NOW(), '%Y-%m-01') THEN estimated_cost ELSE 0 END), 0) AS month_cost
            FROM ai_usage_log WHERE user_id = ?""", userId);

        List<Map<String, Object>> byFeature = db.queryForList("""
            SELECT feature,
                   COUNT(*) AS calls,
                   COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                   COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                   COALESCE(SUM(total_tokens), 0) AS total_tokens,
                   COALESCE(SUM(estimated_cost), 0) AS estimated_cost
            FROM ai_usage_log
            WHERE user_id = ?
            GROUP BY feature
            ORDER BY total_tokens DESC""", userId);

        List<Map<String, Object>> recent = db.queryForList("""
            SELECT id, feature, model, prompt_tokens, completion_tokens, total_tokens,
                   estimated_cost, currency, latency_ms,
                   DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created_at
            FROM ai_usage_log
            WHERE user_id = ?
            ORDER BY id DESC
            LIMIT 30""", userId);

        Timestamp startOfDay = Timestamp.valueOf(LocalDate.now(QUOTA_ZONE).atStartOfDay());
        Map<String, Object> todayRow = db.queryForMap("""
            SELECT COUNT(*) AS today_calls,
                   COALESCE(SUM(CASE WHEN feature IN ('receipt_vision','item_vision') THEN 1 ELSE 0 END), 0) AS today_vision_calls,
                   COALESCE(SUM(total_tokens), 0) AS today_tokens
            FROM ai_usage_log WHERE user_id = ? AND created_at >= ?""", userId, startOfDay);

        Map<String, Object> out = new LinkedHashMap<>(totals);
        out.put("today_calls", toLong(todayRow == null ? null : todayRow.get("today_calls")));
        out.put("today_vision_calls", toLong(todayRow == null ? null : todayRow.get("today_vision_calls")));
        out.put("today_tokens", toLong(todayRow == null ? null : todayRow.get("today_tokens")));
        out.put("daily_call_limit", dailyCallLimit);
        out.put("daily_vision_limit", dailyVisionCallLimit);
        out.put("daily_token_limit", dailyTokenLimit);
        out.put("currency", "CNY");
        out.put("by_feature", byFeature);
        out.put("recent", recent);
        return out;
    }

    public Map<String, Object> adminOverview(int days) {
        int window = Math.max(1, Math.min(days, 365));
        Map<String, Object> summary = db.queryForMap("""
            SELECT COUNT(*) AS total_calls,
                   COUNT(DISTINCT user_id) AS active_users,
                   COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                   COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                   COALESCE(SUM(total_tokens), 0) AS total_tokens,
                   COALESCE(SUM(estimated_cost), 0) AS total_cost
            FROM ai_usage_log
            WHERE created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)""", window);

        List<Map<String, Object>> byUser = db.queryForList("""
            SELECT l.user_id,
                   COALESCE(MAX(u.username), '系统/未知') AS username,
                   COALESCE(MAX(u.email), '') AS email,
                   COUNT(*) AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0) AS prompt_tokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completion_tokens,
                   COALESCE(SUM(l.total_tokens), 0) AS total_tokens,
                   COALESCE(SUM(l.estimated_cost), 0) AS total_cost,
                   DATE_FORMAT(MAX(l.created_at), '%Y-%m-%d %H:%i') AS last_used_at
            FROM ai_usage_log l
            LEFT JOIN user u ON u.id = l.user_id
            WHERE l.created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)
            GROUP BY l.user_id
            ORDER BY total_cost DESC, total_tokens DESC
            LIMIT 100""", window);

        List<Map<String, Object>> byFeature = db.queryForList("""
            SELECT feature,
                   COUNT(*) AS calls,
                   COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                   COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                   COALESCE(SUM(total_tokens), 0) AS total_tokens,
                   COALESCE(SUM(estimated_cost), 0) AS total_cost
            FROM ai_usage_log
            WHERE created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)
            GROUP BY feature
            ORDER BY total_cost DESC, total_tokens DESC""", window);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", window);
        out.put("currency", "CNY");
        out.put("summary", summary);
        out.put("by_user", byUser);
        out.put("by_feature", byFeature);
        return out;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
