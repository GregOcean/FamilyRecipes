package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.PreferenceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/preferences")
public class PreferenceController {
  @Autowired PreferenceService service;

  private Long user(HttpServletRequest request) {
    return (Long) request.getAttribute("userId");
  }

  @GetMapping
  public Result<?> list(HttpServletRequest request) {
    return Result.success(service.list(user(request)));
  }

  @GetMapping("/shared/{userId}")
  public Result<?> shared(@PathVariable Long userId, HttpServletRequest request) {
    return Result.success(service.sharedProfile(userId, user(request)));
  }

  @GetMapping("/recipe/{recipeId}")
  public Result<?> recipe(@PathVariable Long recipeId, HttpServletRequest request) {
    return Result.success(service.forRecipe(recipeId, user(request)));
  }

  @PostMapping
  public Result<?> create(
      @RequestBody PreferenceService.Request body, HttpServletRequest request) {
    return Result.success(service.save(body, null, user(request)));
  }

  @PutMapping("/{id}")
  public Result<?> update(
      @PathVariable Long id,
      @RequestBody PreferenceService.Request body,
      HttpServletRequest request) {
    return Result.success(service.save(body, id, user(request)));
  }

  @DeleteMapping("/{id}")
  public Result<?> delete(@PathVariable Long id, HttpServletRequest request) {
    service.delete(id, user(request));
    return Result.success();
  }
}
