package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.AchievementService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/** 成就徽章：查看进度、标记已看。 */
@RestController
@RequestMapping("/api/achievements")
public class AchievementController {
  @Autowired AchievementService service;

  @GetMapping
  public Result<Map<String, Object>> overview(HttpServletRequest r) {
    return Result.success(service.overview((Long) r.getAttribute("userId")));
  }

  @PostMapping("/seen")
  public Result<Void> seen(@RequestBody(required = false) SeenRequest body, HttpServletRequest r) {
    service.markSeen((Long) r.getAttribute("userId"), body == null ? null : body.codes());
    return Result.success(null);
  }

  public record SeenRequest(List<String> codes) {}
}
