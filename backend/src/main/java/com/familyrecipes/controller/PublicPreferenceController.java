package com.familyrecipes.controller;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.common.Result;
import com.familyrecipes.service.PublicPreferenceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class PublicPreferenceController {
    private final PublicPreferenceService service;
    public PublicPreferenceController(PublicPreferenceService service) { this.service = service; }

    @PostMapping("/preferences/public-share")
    public Result<PublicPreferenceService.ShareResponse> share(@RequestBody PublicPreferenceService.ShareRequest body,
                                                               HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (userId == null) throw new ApiException(401, "Please sign in");
        return Result.success(service.share(body.ids(), userId));
    }

    @GetMapping("/public/preferences/{token}")
    public Result<PublicPreferenceService.Profile> view(@PathVariable String token) {
        return Result.success(service.view(token));
    }
}
