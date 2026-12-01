package com.familyrecipes.controller;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.common.Result;
import com.familyrecipes.service.TrashService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/trash")
public class TrashController {
    private final TrashService service;
    public TrashController(TrashService service) { this.service = service; }

    @GetMapping
    public Result<java.util.List<TrashService.Entry>> list(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (userId == null) throw new ApiException(401, "Please sign in");
        return Result.success(service.list(userId));
    }

    @PostMapping("/{type}/{id:.+}/restore")
    public Result<Void> restore(@PathVariable String type, @PathVariable String id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (userId == null) throw new ApiException(401, "Please sign in");
        service.restore(type, id, userId);
        return Result.success();
    }
}
