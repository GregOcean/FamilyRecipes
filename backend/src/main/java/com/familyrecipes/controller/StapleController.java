package com.familyrecipes.controller;
import com.familyrecipes.common.Result;
import com.familyrecipes.service.StapleService;
import com.familyrecipes.entity.FridgeItem;
import com.familyrecipes.model.ChatShareRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
@RestController @RequestMapping("/api/staples")
public class StapleController {
 @Autowired StapleService service;
 @Autowired com.familyrecipes.service.PublicStapleService publicShare;
 private Long user(HttpServletRequest r){return (Long)r.getAttribute("userId");}
 @GetMapping public Result<?> list(@RequestParam Long kitchenId,HttpServletRequest r){return Result.success(service.list(kitchenId,user(r)));}
 @GetMapping("/matches") public Result<?> matches(@RequestParam Long kitchenId,@RequestParam(required=false) List<Long> ingredientIds,HttpServletRequest r){return Result.success(service.matches(kitchenId,ingredientIds,user(r)));}
 @GetMapping("/{id}") public Result<?> get(@PathVariable Long id,HttpServletRequest r){return Result.success(service.get(id,user(r)));}
 @PostMapping public Result<?> save(@RequestBody StapleService.Staple s,HttpServletRequest r){return Result.success(service.save(s,user(r)));}
 @DeleteMapping("/{id}") public Result<?> delete(@PathVariable Long id,HttpServletRequest r){service.delete(id,user(r));return Result.success();}
 @PostMapping("/{id}/copy") public Result<?> copy(@PathVariable Long id,@RequestParam Long kitchenId,HttpServletRequest r){return Result.success(service.copy(id,kitchenId,user(r)));}
 @PostMapping("/{id}/stock") public Result<?> stock(@PathVariable Long id,@RequestBody FridgeItem item,HttpServletRequest r){return Result.success(service.stock(id,item,user(r)));}
 @PostMapping("/{id}/share") public Result<?> share(@PathVariable Long id,@RequestBody ChatShareRequest b,HttpServletRequest r){return Result.success(service.share(id,b.getGroupId(),user(r),b.getClientMessageId()));}
 @PostMapping("/{id}/public-share") public Result<?> publicShare(@PathVariable Long id,HttpServletRequest r){return Result.success(publicShare.share(id,user(r)));}
}
