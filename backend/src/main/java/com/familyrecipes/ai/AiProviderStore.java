package com.familyrecipes.ai;

import com.familyrecipes.common.ApiException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads the effective receipt/recipe/vision provider chain and owns its admin edits. */
@Service
public class AiProviderStore {
    private static final Logger log = LoggerFactory.getLogger(AiProviderStore.class);
    public static final Set<String> ADMIN_ROUTES = Set.of(
            AiRoutes.RECIPE_TEXT, AiRoutes.RECEIPT_TEXT, AiRoutes.RECEIPT_TEXT_FALLBACK, AiRoutes.VISION);

    private final JdbcTemplate db;
    private final AiRoutes routes;
    private final AiSecretCipher cipher;
    private final RowMapper<AiProvider> mapper;

    public AiProviderStore(JdbcTemplate db, AiRoutes routes, AiSecretCipher cipher) {
        this.db = db;
        this.routes = routes;
        this.cipher = cipher;
        this.mapper = (rs, row) -> {
            BigDecimal inPrice = BigDecimal.ZERO;
            BigDecimal outPrice = BigDecimal.ZERO;
            try {
                BigDecimal inCol = rs.getBigDecimal("input_price_per_million");
                BigDecimal outCol = rs.getBigDecimal("output_price_per_million");
                if (inCol != null) inPrice = inCol;
                if (outCol != null) outPrice = outCol;
            } catch (Exception ignored) {
                // Tolerate pre-migration schema during boot.
            }
            return new AiProvider(
                    rs.getLong("id"), rs.getString("route"), rs.getString("name"), rs.getString("url"),
                    cipher.decrypt(rs.getString("api_key")), rs.getString("model"), rs.getBoolean("enabled"),
                    rs.getInt("sort_order"), rs.getInt("timeout_seconds"), rs.getInt("max_tokens"),
                    rs.getString("reasoning_effort"), rs.getString("thinking_type"),
                    inPrice, outPrice);
        };
    }

    public record Input(Long id, String route, String name, String url, String key, String model,
                        Boolean enabled, Integer timeoutSeconds, Integer maxTokens,
                        String reasoningEffort, String thinkingType,
                        BigDecimal inputPricePerMillion, BigDecimal outputPricePerMillion) {
        public Input(Long id, String route, String name, String url, String key, String model,
                     Boolean enabled, Integer timeoutSeconds, Integer maxTokens,
                     String reasoningEffort, String thinkingType) {
            this(id, route, name, url, key, model, enabled, timeoutSeconds, maxTokens,
                    reasoningEffort, thinkingType, null, null);
        }
    }

    /** Seed the two GLM rows once, so the admin UI has an editable starting point. */
    @PostConstruct
    void seedDefaults() {
        try {
            if (count(AiRoutes.RECEIPT_TEXT) == 0) {
                insertSeed(AiRoutes.RECEIPT_TEXT, "GLM 5.3 Flash（主）", 0);
                if (routes.route(AiRoutes.RECEIPT_TEXT_FALLBACK).configured()
                        || !routes.route(AiRoutes.RECEIPT_TEXT_FALLBACK).getUrl().isBlank()) {
                    insertSeed(AiRoutes.RECEIPT_TEXT_FALLBACK, "GLM 4.7 Flash（免费兜底）", 1);
                }
            }
            if (count(AiRoutes.VISION) == 0) {
                insertSeed(AiRoutes.VISION, "GLM 4.6V Flash（视觉）", 0);
            }
        } catch (DataAccessException e) {
            log.warn("AI provider table is not ready; using environment routes: {}", e.getMessage());
        }
    }

    private int count(String route) {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM ai_provider WHERE route=?", Integer.class, route);
        return count == null ? 0 : count;
    }

    private void insertSeed(String routeName, String name, int sortOrder) {
        var source = routes.route(routeName);
        if (source.getUrl().isBlank() || source.getModel().isBlank()) return;
        db.update("INSERT IGNORE INTO ai_provider(route,name,url,api_key,model,enabled,sort_order,"
                        + "timeout_seconds,max_tokens,reasoning_effort,thinking_type) VALUES(?,?,?,?,?,1,?,?,?,?,?)",
                routeName, name, source.getUrl(), cipher.encrypt(source.getKey()), source.getModel(), sortOrder,
                source.getTimeoutSeconds(), source.getMaxTokens(), source.getReasoningEffort(), source.getThinkingType());
    }

    public List<AiProvider> list(String route) {
        if (route == null || route.isBlank()) {
            return db.query("SELECT * FROM ai_provider ORDER BY route,sort_order,id", mapper);
        }
        requireAdminRoute(route);
        return db.query("SELECT * FROM ai_provider WHERE route=? ORDER BY sort_order,id", mapper, route);
    }

    /** No rows means "use environment defaults"; recipe_text automatically falls back to receipt_text chain. */
    public List<AiModelRoute> chain(String route) {
        if (AiRoutes.RECIPE_TEXT.equals(route)) return recipeTextChain();
        if (AiRoutes.RECEIPT_TEXT.equals(route)) return receiptTextChain();
        List<AiProvider> all = rows(route);
        if (all.isEmpty()) return defaults(route);
        return enabledRoutes(all);
    }

    private List<AiModelRoute> recipeTextChain() {
        List<AiProvider> dedicated = rows(AiRoutes.RECIPE_TEXT);
        if (!dedicated.isEmpty()) {
            List<AiModelRoute> out = new ArrayList<>(enabledRoutes(dedicated));
            List<AiProvider> fallback = rows(AiRoutes.RECEIPT_TEXT_FALLBACK);
            if (fallback.isEmpty()) addIfConfigured(out, routes.route(AiRoutes.RECEIPT_TEXT_FALLBACK));
            else out.addAll(enabledRoutes(fallback));
            return out;
        }
        if (routes.route(AiRoutes.RECIPE_TEXT).configured()) {
            List<AiModelRoute> out = new ArrayList<>();
            addIfConfigured(out, routes.route(AiRoutes.RECIPE_TEXT));
            out.addAll(receiptTextChain());
            return out;
        }
        return receiptTextChain();
    }

    private List<AiModelRoute> receiptTextChain() {
        List<AiProvider> primary = rows(AiRoutes.RECEIPT_TEXT);
        List<AiProvider> fallback = rows(AiRoutes.RECEIPT_TEXT_FALLBACK);
        List<AiModelRoute> out = new ArrayList<>();
        if (primary.isEmpty()) {
            addIfConfigured(out, routes.route(AiRoutes.RECEIPT_TEXT));
        } else {
            out.addAll(enabledRoutes(primary));
        }
        if (fallback.isEmpty()) {
            addIfConfigured(out, routes.route(AiRoutes.RECEIPT_TEXT_FALLBACK));
        } else {
            out.addAll(enabledRoutes(fallback));
        }
        return out;
    }

    private List<AiProvider> rows(String route) {
        return db.query("SELECT * FROM ai_provider WHERE route=? ORDER BY sort_order,id", mapper, route);
    }

    private List<AiModelRoute> enabledRoutes(List<AiProvider> rows) {
        return rows.stream().filter(AiProvider::enabled).map(AiProvider::toRoute).toList();
    }

    public List<AiModelRoute> defaults(String route) {
        List<AiModelRoute> out = new ArrayList<>();
        if (AiRoutes.RECEIPT_TEXT.equals(route) || AiRoutes.RECIPE_TEXT.equals(route)) {
            if (AiRoutes.RECIPE_TEXT.equals(route)) addIfConfigured(out, routes.route(AiRoutes.RECIPE_TEXT));
            addIfConfigured(out, routes.route(AiRoutes.RECEIPT_TEXT));
            addIfConfigured(out, routes.route(AiRoutes.RECEIPT_TEXT_FALLBACK));
        } else if (AiRoutes.VISION.equals(route)) {
            addIfConfigured(out, routes.route(AiRoutes.VISION));
        } else {
            addIfConfigured(out, routes.route(route));
        }
        return out;
    }

    private void addIfConfigured(List<AiModelRoute> out, AiRoutes.Route route) {
        if (route.configured()) out.add(AiModelRoute.from(route.getModel(), route));
    }

    public AiProvider get(long id) {
        List<AiProvider> rows = db.query("SELECT * FROM ai_provider WHERE id=?", mapper, id);
        if (rows.isEmpty()) throw new ApiException(404, "AI 模型配置不存在");
        return rows.get(0);
    }

    public AiProvider save(Input input) {
        if (input == null || input.route() == null || input.name() == null || input.url() == null
                || input.model() == null) throw new ApiException(400, "请填写路由、名称、地址和模型");
        requireAdminRoute(input.route());
        String name = trim(input.name(), 80, "名称");
        String url = trim(input.url(), 500, "地址");
        String model = trim(input.model(), 100, "模型");
        String reasoning = trimNullable(input.reasoningEffort(), 20, "推理档位");
        String thinking = trimNullable(input.thinkingType(), 20, "思考模式");
        if (!Set.of("", "enabled", "disabled").contains(thinking)) throw new ApiException(400, "思考模式只能是空、enabled 或 disabled");
        int timeout = input.timeoutSeconds() == null ? 45 : Math.max(1, Math.min(input.timeoutSeconds(), 180));
        int maxTokens = input.maxTokens() == null ? 4096 : Math.max(1, Math.min(input.maxTokens(), 16384));
        BigDecimal inPrice = cleanPrice(input.inputPricePerMillion());
        BigDecimal outPrice = cleanPrice(input.outputPricePerMillion());
        new AiModelRoute("validate", name, url, "x", model, timeout, maxTokens, reasoning, thinking).validateEndpoint();

        AiProvider existing = input.id() == null ? null : get(input.id());
        String key = input.key() == null ? "" : input.key().trim();
        if (key.length() > 4000) throw new ApiException(400, "密钥过长");
        if (existing != null && key.isBlank()) key = existing.key();
        if (key.isBlank()) throw new ApiException(400, "请填写 API 密钥");
        if (existing != null) {
            if (input.inputPricePerMillion() == null) inPrice = existing.inputPricePerMillion();
            if (input.outputPricePerMillion() == null) outPrice = existing.outputPricePerMillion();
        }
        String encrypted = cipher.encrypt(key);
        try {
            if (existing == null) {
                int sort = nextSort(input.route());
                db.update("INSERT INTO ai_provider(route,name,url,api_key,model,enabled,sort_order,"
                                + "timeout_seconds,max_tokens,reasoning_effort,thinking_type,"
                                + "input_price_per_million,output_price_per_million) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        input.route(), name, url, encrypted, model, input.enabled() == null || input.enabled(),
                        sort, timeout, maxTokens, reasoning, thinking, inPrice, outPrice);
                return get(db.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
            }
            int sort = existing.route().equals(input.route()) ? existing.sortOrder() : nextSort(input.route());
            db.update("UPDATE ai_provider SET route=?,name=?,url=?,api_key=?,model=?,enabled=?,sort_order=?,"
                            + "timeout_seconds=?,max_tokens=?,reasoning_effort=?,thinking_type=?,"
                            + "input_price_per_million=?,output_price_per_million=? WHERE id=?",
                    input.route(), name, url, encrypted, model,
                    input.enabled() == null ? existing.enabled() : input.enabled(), sort,
                    timeout, maxTokens, reasoning, thinking, inPrice, outPrice, existing.id());
            return get(existing.id());
        } catch (DuplicateKeyException e) {
            throw new ApiException(409, "同一路由下名称不能重复");
        }
    }

    private BigDecimal cleanPrice(BigDecimal raw) {
        if (raw == null || raw.compareTo(BigDecimal.ZERO) < 0) return BigDecimal.ZERO;
        if (raw.compareTo(new BigDecimal("10000")) > 0) throw new ApiException(400, "单价超出合理范围");
        return raw.setScale(4, RoundingMode.HALF_UP);
    }

    public AiProvider toggle(long id, Boolean enabled) {
        AiProvider provider = get(id);
        boolean next = enabled == null ? !provider.enabled() : enabled;
        db.update("UPDATE ai_provider SET enabled=? WHERE id=?", next, id);
        return get(id);
    }

    private int nextSort(String route) {
        Integer max = db.queryForObject("SELECT COALESCE(MAX(sort_order),-1) FROM ai_provider WHERE route=?",
                Integer.class, route);
        return (max == null ? -1 : max) + 1;
    }

    public void move(long id, String direction) {
        AiProvider provider = get(id);
        if (!Set.of("up", "down").contains(direction)) throw new ApiException(400, "方向只能是 up 或 down");
        List<AiProvider> rows = list(provider.route());
        int index = -1;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id() == id) index = i;
        int target = "up".equals(direction) ? index - 1 : index + 1;
        if (index < 0 || target < 0 || target >= rows.size()) return;
        AiProvider other = rows.get(target);
        int leftSort = provider.sortOrder();
        int rightSort = other.sortOrder();
        db.update("UPDATE ai_provider SET sort_order=? WHERE id=?", rightSort, provider.id());
        db.update("UPDATE ai_provider SET sort_order=? WHERE id=?", leftSort, other.id());
    }

    private void requireAdminRoute(String route) {
        if (!ADMIN_ROUTES.contains(route)) throw new ApiException(400, "该路由不支持在此配置");
    }

    private String trim(String value, int max, String label) {
        String out = value == null ? "" : value.trim();
        if (out.isEmpty()) throw new ApiException(400, label + "不能为空");
        if (out.length() > max) throw new ApiException(400, label + "过长");
        return out;
    }

    private String trimNullable(String value, int max, String label) {
        String out = value == null ? "" : value.trim();
        if (out.length() > max) throw new ApiException(400, label + "过长");
        return out;
    }
}
