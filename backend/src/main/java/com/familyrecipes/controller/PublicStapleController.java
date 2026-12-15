package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.PublicStapleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api")
class PublicStapleRestController {
  @Autowired PublicStapleService service;

  @GetMapping("/public/staples/{token}")
  public Result<PublicStapleService.PublicStaple> view(@PathVariable String token) {
    return Result.success(service.view(token));
  }

  @GetMapping("/public/staples/{token}/images/{index}")
  public ResponseEntity<Resource> image(@PathVariable String token, @PathVariable int index) {
    Path path = service.image(token, index);
    String lower = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase();
    MediaType type =
        lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            ? MediaType.IMAGE_JPEG
            : lower.endsWith(".gif")
                ? MediaType.IMAGE_GIF
                : lower.endsWith(".webp")
                    ? MediaType.parseMediaType("image/webp")
                    : MediaType.IMAGE_PNG;
    return ResponseEntity.ok()
        .contentType(type)
        .header("X-Content-Type-Options", "nosniff")
        .cacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable())
        .body(new FileSystemResource(path));
  }
}

@Controller
class PublicStaplePageController {
  @GetMapping("/s/{token}")
  public String page() {
    return "forward:/public-staple.html";
  }
}
