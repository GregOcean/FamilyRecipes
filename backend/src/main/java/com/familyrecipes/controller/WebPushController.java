package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.WebPushService;
import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/push")
public class WebPushController {
  @Autowired private WebPushService pushService;

  public record SubscribeBody(
      String endpoint,
      String p256dh,
      String auth,
      @JsonAlias({"user_agent", "userAgent"}) String userAgent) {}

  @GetMapping("/vapid-public-key")
  public Result<Map<String, Object>> vapidPublicKey(HttpServletRequest r) {
    Long uid = (Long) r.getAttribute("userId");
    return Result.success(
        Map.of(
            "public_key", pushService.ensureVapidKeys().publicKeyB64Url(),
            "subscribed_count", pushService.subscriptionCount(uid)));
  }

  @PostMapping("/subscribe")
  public Result<Map<String, Object>> subscribe(@RequestBody SubscribeBody body, HttpServletRequest r) {
    Long uid = (Long) r.getAttribute("userId");
    pushService.subscribe(
        uid,
        new WebPushService.SubscriptionInput(
            body.endpoint(), body.p256dh(), body.auth(), body.userAgent()));
    return Result.success(Map.of("subscribed", true, "count", pushService.subscriptionCount(uid)));
  }

  @PostMapping("/unsubscribe")
  public Result<Map<String, Object>> unsubscribe(
      @RequestBody Map<String, String> body, HttpServletRequest r) {
    Long uid = (Long) r.getAttribute("userId");
    pushService.unsubscribe(uid, body == null ? null : body.get("endpoint"));
    return Result.success(Map.of("subscribed", false, "count", pushService.subscriptionCount(uid)));
  }

  @PostMapping("/test")
  public Result<Map<String, Object>> testPush(HttpServletRequest r) {
    Long uid = (Long) r.getAttribute("userId");
    int delivered = pushService.sendTestPush(uid);
    return Result.success(Map.of("delivered", delivered));
  }
}
