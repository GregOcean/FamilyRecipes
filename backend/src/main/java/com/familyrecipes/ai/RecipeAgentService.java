package com.familyrecipes.ai;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.model.ImportRecord;
import com.familyrecipes.service.ImportParser;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * 单道菜谱文字智能整理 Agent：
 * 用户输入任意一段自然语言描述、群聊分享、视频文案或探店笔记，自动整理为家肴完整结构化菜谱（含菜名、简介、耗时、食材用量、步骤计时、标签、做法外链与饭店外链），
 * 并按用户精确记录本次消耗的 Token 与估算费用。
 */
@Service
public class RecipeAgentService {
    private static final int MAX_INPUT_CHARS = 15_000;
    private static final String SYSTEM_PROMPT = """
        你是一位专业的家庭菜谱结构化助手。请将用户提供的一段自由文本（可能是手写做法、聊天消息、短视频/小红书文案、或外卖/馆子探店笔记）精准提取为单个菜谱的 JSON 对象。
        严格遵守以下规则：
        1. 只基于原文提取与合理归纳菜名、食材、步骤、标签与链接，不要凭空编造原文完全没提到的调料或网址。
        2. 若原文中带有网址（http/https）：
           - 做法教程、视频、菜谱参考类链接（如下厨房、小红书教程、B站、抖音视频等）放入 external_recipes；
           - 外卖菜品、饭店网页、大众点评、美团、饿了么、餐厅店铺类链接放入 restaurant_links。
        3. 只输出如下纯 JSON 对象（不要输出任何 Markdown 解释文字）：
        {
          "name": "菜名（必填，简练准确，不超过40字）",
          "notes": "简介、心得技巧或口味备注（可选）",
          "cooking_time": 20,
          "difficulty": 2,
          "servings": 2,
          "ingredients": [
            {"name": "食材名", "amount": "用量（如200g/2个/少许，未提可省略）", "is_main": true}
          ],
          "steps": [
            {"description": "单步操作说明（不带序号前缀）", "duration": 5}
          ],
          "tags": {
            "cuisine": ["菜系，如家常菜/川菜/粤菜/闽菜/湘菜/日式/西式"],
            "taste": ["口味，如咸鲜/酸甜/麻辣/微辣/清淡/蒜香"],
            "dish_type": ["品类，如热菜/凉菜/汤/主食/甜品"],
            "meal_time": ["餐次，如早餐/午餐/晚餐/夜宵"],
            "custom": ["自定义标签，如快手菜/下饭菜"]
          },
          "external_recipes": [
            {"title": "教程标题", "url": "https://...", "notes": "备注"}
          ],
          "restaurant_links": [
            {"title": "饭店·菜品名", "url": "https://...", "notes": "分店或点单备注"}
          ]
        }
        注：cooking_time 为总耗时整数（分钟，原文未提及可省略）；steps 中的 duration 仅在该步骤明确提到需煮/炖/烤/蒸多少分钟时填写整数，否则省略。
        """;

    private final ChatCompletionClient client;
    private final AiProviderStore providers;
    private final AiRoutes routes;
    private final ImportParser parser;
    private final AiUsageService usageService;
    private final Semaphore slots = new Semaphore(4);

    public RecipeAgentService(ChatCompletionClient client, AiProviderStore providers, AiRoutes routes,
                              ImportParser parser, AiUsageService usageService) {
        this.client = client;
        this.providers = providers;
        this.routes = routes;
        this.parser = parser;
        this.usageService = usageService;
    }

    public record UsageInfo(int promptTokens, int completionTokens, int totalTokens,
                            BigDecimal estimatedCost, String currency, String model) {}

    public record ParsedRecipeDraft(
            String name,
            String notes,
            Integer cookingTime,
            Integer difficulty,
            Integer servings,
            List<ImportRecord.IngredientItem> ingredients,
            List<ImportRecord.StepItem> steps,
            Map<String, List<String>> tags,
            List<ImportRecord.LinkItem> externalRecipes,
            List<ImportRecord.LinkItem> restaurantLinks,
            UsageInfo usage
    ) {}

    public ParsedRecipeDraft parseFromText(Long userId, String rawText) {
        if (userId == null) throw new ApiException(401, "请先登录");
        String body = rawText == null ? "" : rawText.trim();
        if (body.isEmpty()) throw new ApiException(400, "请输入或粘贴菜谱文字内容");
        if (body.length() > MAX_INPUT_CHARS) {
            throw new ApiException(400, "输入文字最多 " + MAX_INPUT_CHARS + " 字");
        }
        List<AiModelRoute> chain = providers != null
                ? providers.chain(AiRoutes.RECIPE_TEXT)
                : List.of(AiModelRoute.from(AiRoutes.RECIPE_TEXT, routes.route(AiRoutes.RECIPE_TEXT)));
        if (chain.stream().noneMatch(AiModelRoute::configured)) {
            throw new ApiException(503, "AI 菜谱整理服务尚未配置模型密钥 / AI recipe parser is not configured");
        }
        if (usageService != null) {
            usageService.checkDailyQuota(userId, AiUsageService.FEATURE_RECIPE_AGENT);
        }
        if (!slots.tryAcquire()) {
            throw new ApiException(429, "AI 整理请求繁忙，请稍后几秒重试");
        }
        long started = System.currentTimeMillis();
        try {
            List<Map<String, Object>> messages = List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", "请将以下内容整理为菜谱 JSON：\n\n" + body)
            );
            ChatCompletionClient.Completion<ImportRecord> completion =
                    client.completeChain(chain, messages, this::parseRecord);
            long latency = System.currentTimeMillis() - started;
            ImportRecord r = completion.value();
            UsageInfo usageInfo = null;
            if (usageService != null) {
                AiUsageService.RecordedCall rec = usageService.record(
                        userId,
                        AiUsageService.FEATURE_RECIPE_AGENT,
                        AiRoutes.RECIPE_TEXT,
                        completion.provider(),
                        completion.model(),
                        completion.usage(),
                        latency);
                usageInfo = new UsageInfo(rec.promptTokens(), rec.completionTokens(), rec.totalTokens(),
                        rec.estimatedCost(), rec.currency(), rec.model());
            } else {
                var u = completion.usage();
                usageInfo = new UsageInfo(u.promptTokens(), u.completionTokens(), u.totalTokens(),
                        BigDecimal.ZERO, "CNY", completion.model());
            }
            return new ParsedRecipeDraft(
                    r.getName(),
                    r.getNotes(),
                    r.getCookingTime(),
                    r.getDifficulty(),
                    r.getServings(),
                    r.getIngredients() == null ? List.of() : r.getIngredients(),
                    r.getSteps() == null ? List.of() : r.getSteps(),
                    r.getTags() == null ? Map.of() : r.getTags(),
                    mergeLinks(r.getUrl(), r.getSource(), r.getExternalRecipes(), r.getName()),
                    mergeLinks(r.getRestaurantUrl(), r.getRestaurantName(), r.getRestaurantLinks(), r.getName()),
                    usageInfo
            );
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(502, "AI 整理失败，请检查内容或稍后重试", e);
        } finally {
            slots.release();
        }
    }

    ImportRecord parseRecord(String content) {
        ImportParser.ParseResult parsed = parser.parse("agent.json", content.getBytes(StandardCharsets.UTF_8));
        if (parsed.records().isEmpty()) {
            throw new IllegalArgumentException("AI returned empty recipe list");
        }
        ImportRecord record = parsed.records().get(0);
        if (record.getName() == null || record.getName().isBlank()) {
            throw new IllegalArgumentException("AI output missing dish name");
        }
        return record;
    }

    private static List<ImportRecord.LinkItem> mergeLinks(String singleUrl, String singleTitle,
                                                          List<ImportRecord.LinkItem> items, String fallbackTitle) {
        var out = new java.util.ArrayList<ImportRecord.LinkItem>();
        var seen = new java.util.LinkedHashSet<String>();
        if (singleUrl != null && !singleUrl.isBlank() && seen.add(singleUrl.trim())) {
            String title = (singleTitle != null && !singleTitle.isBlank()) ? singleTitle.trim() : fallbackTitle;
            out.add(new ImportRecord.LinkItem(title, singleUrl.trim(), null));
        }
        if (items != null) {
            for (ImportRecord.LinkItem item : items) {
                if (item != null && item.url() != null && !item.url().isBlank() && seen.add(item.url().trim())) {
                    String title = (item.title() != null && !item.title().isBlank()) ? item.title().trim() : fallbackTitle;
                    out.add(new ImportRecord.LinkItem(title, item.url().trim(), item.notes()));
                }
            }
        }
        return out;
    }
}
