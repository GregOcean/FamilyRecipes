package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.FeedbackService;
import com.familyrecipes.util.ClientAddress;
import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/feedback")
public class FeedbackController {
  @Autowired private FeedbackService feedback;

  public record FeedbackBody(
      String category,
      String content,
      List<String> images,
      String contact,
      @JsonAlias({"app_version", "appVersion"}) String appVersion,
      @JsonAlias({"device_info", "deviceInfo"}) String deviceInfo) {}

  @PostMapping
  public Result<Map<String, Object>> submit(
      @RequestBody FeedbackBody body, HttpServletRequest request) {
    Long userId = (Long) request.getAttribute("userId");
    return Result.success(
        feedback.submit(
            userId,
            ClientAddress.of(request),
            new FeedbackService.SubmitInput(
                body.category(),
                body.content(),
                body.images(),
                body.contact(),
                body.appVersion(),
                body.deviceInfo())));
  }

  @GetMapping("/my")
  public Result<List<Map<String, Object>>> myFeedback(HttpServletRequest request) {
    Long userId = (Long) request.getAttribute("userId");
    return Result.success(feedback.myFeedback(userId));
  }
}
