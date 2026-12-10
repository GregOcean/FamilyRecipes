package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.RecipeUserShareService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class RecipeUserShareController {
    @Autowired RecipeUserShareService service;

    @PostMapping("/api/recipes/{id}/share-to")
    public Result<Map<String, Object>> share(@PathVariable Long id, @RequestBody Map<String, Long> body,
                                             HttpServletRequest request) {
        return Result.success(service.share(id, (Long) request.getAttribute("userId"), body.get("user_id")));
    }
}
