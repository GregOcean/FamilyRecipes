package com.familyrecipes.controller;

import com.familyrecipes.ai.AiUsageService;
import com.familyrecipes.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 当前登录用户查看自己的各项 AI Agent Token 消耗与费用明细。 */
@RestController
@RequestMapping("/api/ai/usage")
public class AiUsageController {
    private final AiUsageService usageService;

    public AiUsageController(AiUsageService usageService) {
        this.usageService = usageService;
    }

    @GetMapping("/my")
    public Result<Map<String, Object>> myUsage(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(usageService.myUsage(userId));
    }
}
