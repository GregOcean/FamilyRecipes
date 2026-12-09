package com.familyrecipes.controller;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.service.PublicRecipePageRenderer;
import com.familyrecipes.service.RecipeShareService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** 把 /r/{token} 直接渲染成带 OG 标签的 HTML，微信里可以出菜谱卡片。 */
@Controller
public class PublicRecipePageController {
  private static final MediaType HTML = MediaType.parseMediaType("text/html;charset=UTF-8");

  @Autowired RecipeShareService service;
  @Autowired PublicRecipePageRenderer renderer;

  @GetMapping(value = "/r/{token}", produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> page(
      @PathVariable String token,
      @RequestParam(required = false) String lang,
      HttpServletRequest request) {
    String language = language(lang, request.getHeader("Accept-Language"));
    String baseUrl = baseUrl(request);
    try {
      String html = renderer.render(service.view(token), token, language, baseUrl);
      return response(html, 200);
    } catch (ApiException e) {
      if (e.getStatus() != 404) throw e;
      return response(renderer.renderError(language, baseUrl), 404);
    }
  }

  private ResponseEntity<String> response(String html, int status) {
    return ResponseEntity.status(status)
        .contentType(HTML)
        .cacheControl(CacheControl.noStore())
        .header("X-Robots-Tag", "noindex, nofollow")
        .header("Referrer-Policy", "no-referrer")
        .header("Vary", "Accept-Language")
        .header(
            "Content-Security-Policy",
            "default-src 'none'; img-src 'self' https: data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'")
        .body(html);
  }

  private String language(String requested, String acceptLanguage) {
    String value = requested == null ? "" : requested.trim().toLowerCase();
    if (value.startsWith("en")) return "en";
    if (value.startsWith("zh")) return "zh";
    String header = acceptLanguage == null ? "" : acceptLanguage.trim().toLowerCase();
    if (header.startsWith("en")) return "en";
    return "zh";
  }

  private String baseUrl(HttpServletRequest request) {
    String scheme = first(request.getHeader("X-Forwarded-Proto"));
    if (scheme == null) scheme = request.getScheme();
    String host = first(request.getHeader("X-Forwarded-Host"));
    if (host == null) host = request.getHeader("Host");
    if (host == null || host.isBlank()) {
      int port = request.getServerPort();
      boolean standard = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
      host = request.getServerName() + (standard ? "" : ":" + port);
    }
    return scheme + "://" + host;
  }

  private String first(String value) {
    if (value == null || value.isBlank()) return null;
    int comma = value.indexOf(',');
    return (comma < 0 ? value : value.substring(0, comma)).trim();
  }
}
