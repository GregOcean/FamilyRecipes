package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.entity.Kitchen;
import com.familyrecipes.service.KitchenMemoService;
import com.familyrecipes.service.KitchenService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/kitchens")
public class KitchenController {
  @Autowired private KitchenService service;
  @Autowired private KitchenMemoService memoService;

  @GetMapping
  public Result<List<Kitchen>> list(HttpServletRequest r) {
    return Result.success(service.list((Long) r.getAttribute("userId")));
  }

  @PostMapping
  public Result<Kitchen> create(@RequestBody Kitchen k, HttpServletRequest r) {
    return Result.success(
        service.create(k.getGroupId(), k.getName(), (Long) r.getAttribute("userId")));
  }

  @PutMapping("/{id}")
  public Result<Kitchen> rename(
      @PathVariable Long id, @RequestBody Kitchen k, HttpServletRequest r) {
    return Result.success(service.rename(id, k.getName(), (Long) r.getAttribute("userId")));
  }

  @GetMapping("/{id}/memo")
  public Result<Map<String, Object>> getMemo(@PathVariable Long id, HttpServletRequest r) {
    return Result.success(memoService.get(id, (Long) r.getAttribute("userId")));
  }

  @PutMapping("/{id}/memo")
  public Result<Map<String, Object>> saveMemo(
      @PathVariable Long id, @RequestBody MemoPayload body, HttpServletRequest r) {
    return Result.success(
        memoService.save(
            id,
            (Long) r.getAttribute("userId"),
            body == null ? "" : body.content(),
            body == null ? "[]" : body.spansJson(),
            body == null ? "charcoal" : body.penKey()));
  }

  public record MemoPayload(String content, String spansJson, String penKey) {}
}
