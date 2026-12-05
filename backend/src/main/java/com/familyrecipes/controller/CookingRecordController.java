package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.entity.CookingHistory;
import com.familyrecipes.service.RecipeWorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's cooking diary across every recipe. */
@RestController
@RequestMapping("/api/cooking-records")
public class CookingRecordController {
  @Autowired RecipeWorkflowService service;

  @GetMapping
  public Result<List<CookingHistory>> records(
      @RequestParam(name = "recipe_id", required = false) Long recipeId,
      HttpServletRequest request) {
    return Result.success(service.allRecords((Long) request.getAttribute("userId"), recipeId));
  }
}
