package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.RecipeShareService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 菜谱公开快照的生成、读取、封面图和撤销。 */
@RestController
@RequestMapping("/api")
public class PublicRecipeController {
  @Autowired RecipeShareService service;

  @PostMapping("/recipes/{id}/public-share")
  public Result<RecipeShareService.Share> share(
      @PathVariable Long id, HttpServletRequest request) {
    Long userId = (Long) request.getAttribute("userId");
    return Result.success(service.share(id, userId));
  }

  @GetMapping("/public/recipes/{token}")
  public Result<RecipeShareService.PublicView> view(@PathVariable String token) {
    return Result.success(service.view(token));
  }

  @GetMapping("/public/recipes/{token}/cover")
  public ResponseEntity<Resource> cover(@PathVariable String token) {
    return image(service.cover(token));
  }

  @GetMapping("/public/recipes/{token}/steps/{number}")
  public ResponseEntity<Resource> stepImage(
      @PathVariable String token, @PathVariable int number) {
    return image(service.stepImage(token, number));
  }

  @GetMapping("/public/recipes/{token}/images/{index}")
  public ResponseEntity<Resource> galleryImage(
      @PathVariable String token, @PathVariable int index) {
    return image(service.galleryImage(token, index));
  }

  private ResponseEntity<Resource> image(Path path) {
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
        .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
        .body(new FileSystemResource(path));
  }
}
