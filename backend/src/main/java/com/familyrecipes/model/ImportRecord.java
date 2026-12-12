package com.familyrecipes.model;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** 批量导入中间表示：只强校验菜名，其他字段允许缺失。 */
@Data
public class ImportRecord {
    private String name;                          // 必填，唯一强校验字段
    private List<String> ingredients;             // 可选
    private List<String> steps;                   // 可选
    private Map<String, List<String>> tags;       // 可选（tagType → 多个 tagValue）
    private Integer servings;                     // 可选
    private String notes;                         // 可选
    private String url;                           // 可选
    private String source;                        // 可选
    private List<String> images;                  // 可选（本轮只记录，不下载）
    private String rawJson;                       // 原始记录，写入导入历史便于排查
}
