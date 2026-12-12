package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.ImportService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 用户级批量导入：上传文件 → 解析 → 自动生成菜谱 → 导入历史记录。 */
@RestController
@RequestMapping("/api/import")
public class ImportController {
    private final ImportService importService;

    public ImportController(ImportService importService) {
        this.importService = importService;
    }

    /** 上传 JSON/CSV/TSV/纯文本；只有菜名必填。kitchen_id 可选，默认落到私人厨房。 */
    @PostMapping("/upload")
    public Result<ImportService.Result> upload(@RequestParam("file") MultipartFile file,
                                               @RequestParam(value = "kitchen_id", required = false) Long kitchenId,
                                               HttpServletRequest request) throws IOException {
        Long userId = (Long) request.getAttribute("userId");
        if (file == null || file.isEmpty()) return Result.error(400, "请选择要导入的文件");
        return Result.success(importService.importBatch(userId, kitchenId, file.getOriginalFilename(), file.getBytes()));
    }

    /** 导入历史：按时间倒序，带菜谱封面/描述，方便回看和继续修改。 */
    @GetMapping("/history")
    public Result<List<Map<String, Object>>> history(@RequestParam(value = "status", required = false) String status,
                                                     @RequestParam(value = "limit", defaultValue = "200") int limit,
                                                     HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.history(userId, status, limit));
    }

    /** 用户确认已改好这条导入菜谱。 */
    @PostMapping("/history/{id}/reviewed")
    public Result<Boolean> reviewed(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.markReviewed(userId, id) > 0);
    }

    /** 可复制的格式说明和示例，App 里直接展示给用户。 */
    @GetMapping("/template")
    public Result<Map<String, Object>> template() {
        return Result.success(Map.of(
            "format", "json",
            "fields", List.of(
                Map.of("name", "name", "required", true, "note", "菜名，必填，最多100字"),
                Map.of("name", "ingredients", "required", false, "note", "食材，字符串数组，或用顿号/分号分隔的一行"),
                Map.of("name", "steps", "required", false, "note", "做法，字符串数组，每个元素一步"),
                Map.of("name", "tags", "required", false, "note", "标签对象：meal_time 时间/早餐、dish_type 属性/汤、main_ingredient、special"),
                Map.of("name", "notes", "required", false, "note", "备注"),
                Map.of("name", "servings", "required", false, "note", "份数"),
                Map.of("name", "url", "required", false, "note", "外部做法原链接"),
                Map.of("name", "restaurant_links", "required", false, "note", "外部饭店/外卖链接数组 [{title, url, notes}]（仅自己、好友、群成员可见）"),
                Map.of("name", "images", "required", false, "note", "图片URL数组，暂时只记录，建议导入后手动补图")
            ),
            "example", ImportTemplates.EXAMPLE_JSON,
            "csv_example", ImportTemplates.EXAMPLE_CSV
        ));
    }
}
