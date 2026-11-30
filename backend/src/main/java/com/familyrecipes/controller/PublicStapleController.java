package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.service.PublicStapleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class PublicStapleRestController {
  @Autowired PublicStapleService service;

  @GetMapping("/public/staples/{token}")
  public Result<PublicStapleService.PublicStaple> view(@PathVariable String token) {
    return Result.success(service.view(token));
  }
}

@Controller
class PublicStaplePageController {
  @GetMapping("/s/{token}")
  public String page() {
    return "forward:/public-staple.html";
  }
}
