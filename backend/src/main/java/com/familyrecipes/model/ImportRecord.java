package com.familyrecipes.model;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** 批量导入中间表示：只强校验菜名，其他所有菜谱元素均可选导入。 */
@Data
public class ImportRecord {
    public record IngredientItem(String name, String amount, Boolean isMain) { }
    public record StepItem(String description, Integer duration) { }
    public record LinkItem(String title, String url, String notes) { }

    private String name;                          // 必填，唯一强校验字段（1-100字）
    private String notes;                         // 可选：简介 / 心得 / 备注（写入 description）
    private Integer cookingTime;                  // 可选：烹饪总耗时（分钟，1-10080）
    private Integer difficulty;                   // 可选：难度（1-5：简单/较易/适中/较难/困难）
    private Integer servings;                     // 可选：份数（1-50）
    private String visibility;                    // 可选：可见性（group 默认 / private 仅自己可见）
    private List<IngredientItem> ingredients;     // 可选：食材（支持名称、用量 amount、是否主料 isMain）
    private List<StepItem> steps;                 // 可选：步骤（支持步骤描述 description、单步计时分钟 duration）
    private Map<String, List<String>> tags;       // 可选：标签（taste/cuisine/meal_time/dish_type/main_ingredient/custom/special）
    private String url;                           // 可选：单条外部做法链接简写
    private String source;                        // 可选：单条外部做法来源名
    private List<LinkItem> externalRecipes;       // 可选：多条外部做法参考链接 [{title, url, notes}]
    private String restaurantUrl;                 // 可选：单条外部饭店/外卖链接简写（非公开）
    private String restaurantName;                // 可选：单条饭店/菜品名称
    private List<LinkItem> restaurantLinks;       // 可选：多条外部饭店/外卖链接 [{title, url, notes}]（非公开）
    private List<String> images;                  // 可选：图片URL记录（不自动下载外网图，导入后在App补图）
    private String rawJson;                       // 原始记录（合法 JSON），写入导入历史便于排查
}
