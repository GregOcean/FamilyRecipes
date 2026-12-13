package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.entity.MealArrangement;
import com.familyrecipes.service.MealService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/meals")
public class MealController {
  @Autowired MealService service;

  @GetMapping
  public Result<List<MealArrangement>> list(@RequestParam Long kitchenId, HttpServletRequest r) {
    return Result.success(service.list((Long) r.getAttribute("userId"), kitchenId));
  }

  @GetMapping("/{id}")
  public Result<MealArrangement> get(@PathVariable Long id, HttpServletRequest r) {
    return Result.success(service.get(id, (Long) r.getAttribute("userId")));
  }

  @PostMapping
  public Result<MealArrangement> save(@RequestBody MealArrangement m, HttpServletRequest r) {
    return Result.success(service.save(m, (Long) r.getAttribute("userId")));
  }

  /** 原地流转为「备菜中」状态（记录认领备菜人，不克隆新贴纸）。 */
  @PostMapping("/{id}/claim-prep")
  public Result<MealArrangement> claimPrep(@PathVariable Long id, HttpServletRequest r) {
    return Result.success(service.claimPrep(id, (Long) r.getAttribute("userId")));
  }

  @DeleteMapping("/{id}")
  public Result<Map<String, Object>> delete(@PathVariable Long id, HttpServletRequest r) {
    service.delete(id, (Long) r.getAttribute("userId"));
    return Result.success(Map.of("deleted", true));
  }

  /** 勾选某道菜已完成（做菜结束回写也走同一份数据）。 */
  @PostMapping("/{id}/dishes/{index}/cooked")
  public Result<MealArrangement> cooked(
      @PathVariable Long id,
      @PathVariable int index,
      @RequestBody(required = false) CookingFlag body,
      HttpServletRequest r) {
    boolean cooked = body == null || body.cooked() == null || body.cooked();
    return Result.success(
        service.setDishCooked(id, (Long) r.getAttribute("userId"), index, cooked));
  }

  /** 一键标记整顿菜单全部做完（或取消整顿完成），直观完成备菜闭环并通知群聊。 */
  @PostMapping("/{id}/complete")
  public Result<MealArrangement> complete(
      @PathVariable Long id,
      @RequestBody(required = false) CookingFlag body,
      HttpServletRequest r) {
    boolean cooked = body == null || body.cooked() == null || body.cooked();
    return Result.success(
        service.completeMeal(id, (Long) r.getAttribute("userId"), cooked));
  }

  /** 把没有菜谱的菜一键存为自己的菜谱草稿。 */
  @PostMapping("/{id}/dishes/{index}/recipe")
  public Result<Map<String, Object>> draftRecipe(
      @PathVariable Long id, @PathVariable int index, HttpServletRequest r) {
    return Result.success(
        service.draftRecipeFromDish(id, (Long) r.getAttribute("userId"), index));
  }

  public record CookingFlag(Boolean cooked) {}

  @PostMapping("/{id}/share")
  public Result<com.familyrecipes.model.Message> share(
      @PathVariable Long id,
      @RequestBody com.familyrecipes.model.ChatShareRequest body,
      HttpServletRequest r) {
    return Result.success(
        service.share(
            id,
            body.getGroupId(),
            (Long) r.getAttribute("userId"),
            body.getClientMessageId()));
  }
}
