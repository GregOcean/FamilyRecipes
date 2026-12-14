package com.familyrecipes.controller;

import com.familyrecipes.common.*;
import com.familyrecipes.entity.*;
import com.familyrecipes.service.RecipeWorkflowService;
import com.familyrecipes.translation.TranslationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/recipes")
public class RecipeWorkflowController {
  @Autowired RecipeWorkflowService service;

  @GetMapping("/browse")
  public Result<PageResult<Recipe>> browse(
      @RequestParam(required = false) Long kitchenId,
      @RequestParam(defaultValue = "discovery") String scope,
      @RequestParam(defaultValue = "all") String origin,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "") String taste,
      @RequestParam(defaultValue = "") String cuisine,
      @RequestParam(defaultValue = "") String sources,
      @RequestParam(defaultValue = "") String tastes,
      @RequestParam(defaultValue = "") String cuisines,
      @RequestParam(defaultValue = "") String times,
      @RequestParam(defaultValue = "") String stocks,
      @RequestParam(defaultValue = "") String scene,
      @RequestParam(required = false) Integer minutes,
      @RequestParam(required = false) Integer missing,
      @RequestParam(defaultValue = "false") boolean known,
      @RequestParam(defaultValue = "0") String seed,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(required = false) Long likedByUserId,
      @RequestParam(defaultValue = "") String likedByUserIds,
      @RequestParam(defaultValue = "any") String likeMatchMode,
      HttpServletRequest r) {
    boolean english = "en".equals(TranslationService.language(r.getHeader("Accept-Language")));
    return Result.success(
        service.browse(
            (Long) r.getAttribute("userId"),
            kitchenId,
            scope,
            origin,
            keyword,
            taste,
            minutes,
            missing,
            known,
            seed,
            page,
            cuisine,
            sources,
            tastes,
            cuisines,
            times,
            stocks,
            likedByUserId,
            likedByUserIds,
            likeMatchMode,
            scene,
            english));
  }

  /** 点开搜索框时的零输入智能灵感词：融合冰箱现有生鲜、临期食材、公告板关键词与当前饭点。 */
  @GetMapping("/search-hints")
  public Result<List<Map<String, String>>> searchHints(
      @RequestParam(required = false) Long kitchenId, HttpServletRequest r) {
    boolean english = "en".equals(TranslationService.language(r.getHeader("Accept-Language")));
    return Result.success(
        service.searchHints((Long) r.getAttribute("userId"), kitchenId, english));
  }

  /** 录入菜谱时的实时去重与复用辅助：按输入菜名查找本人已建、同群家人已建及公开库中的相似菜谱。 */
  @GetMapping("/similar")
  public Result<List<Map<String, Object>>> similar(
      @RequestParam(defaultValue = "") String name,
      @RequestParam(required = false) Long excludeId,
      HttpServletRequest r) {
    return Result.success(
        service.findSimilarForEditor((Long) r.getAttribute("userId"), name, excludeId));
  }

  @PostMapping("/{id}/adapt")
  public Result<Recipe> adapt(
      @PathVariable Long id, @RequestBody Map<String, Long> b, HttpServletRequest r) {
    return Result.success(service.adapt(id, (Long) r.getAttribute("userId"), b.get("kitchenId")));
  }

  @PutMapping("/{id}/known")
  public Result<Void> known(
      @PathVariable Long id, @RequestBody Map<String, Boolean> b, HttpServletRequest r) {
    service.known(id, (Long) r.getAttribute("userId"), Boolean.TRUE.equals(b.get("known")));
    return Result.success();
  }

  @GetMapping("/{id}/records")
  public Result<List<CookingHistory>> records(@PathVariable Long id, HttpServletRequest r) {
    return Result.success(service.records(id, (Long) r.getAttribute("userId")));
  }

  @PostMapping("/{id}/records")
  public Result<Void> record(
      @PathVariable Long id, @RequestBody CookingHistory h, HttpServletRequest r) {
    service.record(id, (Long) r.getAttribute("userId"), h);
    return Result.success();
  }
}
