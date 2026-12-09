package com.familyrecipes.controller;

import com.familyrecipes.common.Result;
import com.familyrecipes.entity.FridgeItem;
import com.familyrecipes.entity.Ingredient;
import com.familyrecipes.entity.ReminderSetting;
import com.familyrecipes.service.FridgeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 冰箱管理控制器
 */
@RestController
@RequestMapping("/api/fridge")
public class FridgeController {

    @Autowired
    private FridgeService fridgeService;
    @Autowired private com.familyrecipes.service.IngredientResolutionService resolution;
    @PostMapping("/ingredients/resolve") public Result<java.util.List<com.familyrecipes.service.IngredientResolutionService.Resolution>> resolve(@RequestBody com.familyrecipes.service.IngredientResolutionService.Request body,HttpServletRequest request) {
        return Result.success(resolution.resolve((Long)request.getAttribute("userId"),body));
    }
    @PostMapping("/ingredients/estimate") public Result<com.familyrecipes.service.IngredientResolutionService.Estimate> estimate(@RequestBody com.familyrecipes.service.IngredientResolutionService.EstimateRequest body) {return Result.success(resolution.estimate(body));}


    @PostMapping("/items/{id}/status")
    public Result<Void> status(@PathVariable Long id,@RequestBody java.util.Map<String,String> body,HttpServletRequest r) {
        fridgeService.changeStatus(id,(Long)r.getAttribute("userId"),body.getOrDefault("status",""));return Result.success();
    }
    /**
     * 添加食材到冰箱
     */
    @PostMapping("/items")
    public Result<FridgeItem> addItem(@RequestBody FridgeItem item, HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            item.setUserId(userId);
            FridgeItem created = fridgeService.addItem(item);
            return Result.success(created);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 更新冰箱食材
     */
    @PutMapping("/items/{id}")
    public Result<FridgeItem> updateItem(@PathVariable Long id,
                                         @RequestBody FridgeItem item,
                                         HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            item.setId(id);
            item.setUserId(userId);
            FridgeItem updated = fridgeService.updateItem(item);
            return Result.success(updated);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 标记为已消耗
     */
    @PostMapping("/items/{id}/consume")
    public Result<Void> markAsConsumed(@PathVariable Long id, HttpServletRequest request) {
        try {
            fridgeService.markAsConsumed(id, (Long) request.getAttribute("userId"));
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 删除食材
     */
    @DeleteMapping("/items/{id}")
    public Result<Void> deleteItem(@PathVariable Long id, HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            fridgeService.deleteItem(id, userId);
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 获取冰箱食材列表
     */
    @GetMapping("/items")
    public Result<List<FridgeItem>> getFridgeItems(@RequestParam Long kitchenId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        List<FridgeItem> items = fridgeService.getUserFridgeItems(userId, kitchenId);
        return Result.success(items);
    }
    
    /**
     * 获取已消耗的食材列表
     */
    @GetMapping("/items/consumed")
    public Result<List<FridgeItem>> getConsumedItems(@RequestParam Long kitchenId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        List<FridgeItem> items = fridgeService.getConsumedItems(userId, kitchenId);
        return Result.success(items);
    }

    /**
     * 获取即将过期的食材
     */
    @GetMapping("/items/expiring")
    public Result<List<FridgeItem>> getExpiringItems(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        List<FridgeItem> items = fridgeService.getExpiringItems(userId);
        return Result.success(items);
    }

    /**
     * 获取提醒设置
     */
    @GetMapping("/reminder-settings")
    public Result<ReminderSetting> getReminderSetting(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        ReminderSetting setting = fridgeService.getReminderSetting(userId);
        return Result.success(setting);
    }

    /**
     * 更新提醒设置
     */
    @PutMapping("/reminder-settings")
    public Result<Void> updateReminderSetting(@RequestBody ReminderSetting setting,
                                               HttpServletRequest request) {
        try {
            Long userId = (Long) request.getAttribute("userId");
            setting.setUserId(userId);
            fridgeService.updateReminderSetting(setting);
            return Result.success();
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }

    /**
     * 搜索食材
     */
    @GetMapping("/ingredients/search")
    public Result<List<Ingredient>> searchIngredients(@RequestParam String keyword) {
        List<Ingredient> ingredients = fridgeService.searchIngredients(keyword);
        return Result.success(ingredients);
    }

    @GetMapping("/ingredients/{id}")
    public Result<Ingredient> ingredient(@PathVariable Long id) {
        return Result.success(fridgeService.getIngredient(id));
    }

    @GetMapping("/ingredients/preview")
    public Result<Ingredient> previewIngredient(@RequestParam String name) {
        return Result.success(fridgeService.previewIngredient(name));
    }

    /**
     * 创建食材
     */
    @PostMapping("/ingredients")
    public Result<Ingredient> createIngredient(@RequestBody Ingredient ingredient) {
        try {
            Ingredient created = fridgeService.getOrCreateIngredient(
                ingredient.getName(),
                ingredient.getCategory(), ingredient.getCategoryId()
            );
            return Result.success(created);
        } catch (com.familyrecipes.common.ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new com.familyrecipes.common.ApiException(500, "请求处理失败", e);
        }
    }
}

