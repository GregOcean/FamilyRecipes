package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.ImportService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 用户级批量导入：上传 JSON 文件 → 解析全量嵌套元素 → 自动生成菜谱 → 导入历史记录。 */
@RestController
@RequestMapping("/api/import")
public class ImportController {
    private final ImportService importService;

    public ImportController(ImportService importService) {
        this.importService = importService;
    }

    /** 上传 JSON（.json）文件；只有菜名必填。kitchen_id 可选，默认落到私人厨房。 */
    @PostMapping("/upload")
    public Result<ImportService.Result> upload(@RequestParam("file") MultipartFile file,
                                               @RequestParam(value = "kitchen_id", required = false) Long kitchenId,
                                               HttpServletRequest request) throws IOException {
        Long userId = (Long) request.getAttribute("userId");
        if (file == null || file.isEmpty()) return Result.error(400, "请选择要导入的 JSON 文件");
        return Result.success(importService.importBatch(userId, kitchenId, file.getOriginalFilename(), file.getBytes()));
    }

    /** 一级导入历史：按批次返回每次导入的基本信息与统计。 */
    @GetMapping("/batches")
    public Result<List<ImportService.BatchSummary>> batches(@RequestParam(value = "limit", defaultValue = "100") int limit,
                                                            HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.listBatches(userId, limit));
    }

    /** 二级导入历史：查看单次导入的基本信息与本次实际菜单列表。 */
    @GetMapping("/batches/{batchId}")
    public Result<ImportService.BatchDetail> batchDetail(@PathVariable String batchId,
                                                         @RequestParam(value = "status", required = false) String status,
                                                         HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.getBatchDetail(userId, batchId, status));
    }

    /** 按批次整体删除某次导入：软删除该次导入创建的菜谱并清理该次导入历史记录。 */
    @DeleteMapping("/batches/{batchId}")
    public Result<ImportService.DeleteBatchResult> deleteBatch(@PathVariable String batchId,
                                                               HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.deleteBatch(userId, batchId));
    }

    /** 导入历史：按时间倒序（兼容按 batch_id 过滤），方便回看和继续修改。 */
    @GetMapping("/history")
    public Result<List<Map<String, Object>>> history(@RequestParam(value = "batch_id", required = false) String batchId,
                                                     @RequestParam(value = "status", required = false) String status,
                                                     @RequestParam(value = "limit", defaultValue = "200") int limit,
                                                     HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.history(userId, batchId, status, limit));
    }

    /** 用户确认已改好这条导入菜谱。 */
    @PostMapping("/history/{id}/reviewed")
    public Result<Boolean> reviewed(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(importService.markReviewed(userId, id) > 0);
    }

    /** 可复制的 AI 整理提示词与 JSON 字段规范。 */
    @GetMapping("/template")
    public Result<Map<String, Object>> template() {
        return Result.success(Map.of(
            "format", "json",
            "fields", List.of(
                Map.of("name", "name", "required", true, "note", "菜名，唯一必填字段，最多100字"),
                Map.of("name", "notes", "required", false, "note", "简介 / 心得 / 备注"),
                Map.of("name", "cooking_time", "required", false, "note", "总耗时（整数，分钟，1-10080）"),
                Map.of("name", "difficulty", "required", false, "note", "难度 1-5（1简单、2较易、3适中、4较难、5困难）"),
                Map.of("name", "servings", "required", false, "note", "份数（1-50）"),
                Map.of("name", "visibility", "required", false, "note", "可见性：group（默认，厨房/群组可见）或 private（仅自己可见）"),
                Map.of("name", "ingredients", "required", false, "note", "食材对象数组 [{name, amount, is_main}]"),
                Map.of("name", "steps", "required", false, "note", "做法步骤数组 [{description, duration(可选倒计时分钟数)}]"),
                Map.of("name", "tags", "required", false, "note", "标签对象：{cuisine, taste, dish_type, meal_time, main_ingredient, custom, special}"),
                Map.of("name", "external_recipes", "required", false, "note", "外部做法参考链接数组 [{title, url, notes}]"),
                Map.of("name", "restaurant_links", "required", false, "note", "外部饭店/外卖链接数组 [{title, url, notes}]（仅自己、好友、同群成员可见，永不公开）")
            ),
            "ai_prompt", ImportTemplates.AI_PROMPT,
            "example", ImportTemplates.EXAMPLE_JSON
        ));
    }
}
