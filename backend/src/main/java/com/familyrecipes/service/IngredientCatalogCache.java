package com.familyrecipes.service;

import com.familyrecipes.entity.Ingredient;
import com.familyrecipes.mapper.IngredientMapper;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.List;

/** 食材目录缓存；目录新增/导入后显式失效，避免每次 suggest 全表扫描。 */
@Service
public class IngredientCatalogCache {

    private final IngredientMapper ingredients;

    public IngredientCatalogCache(IngredientMapper ingredients) {
        this.ingredients = ingredients;
    }

    @Cacheable(cacheNames = "ingredientCatalog", key = "'all'")
    public List<Ingredient> all() {
        return ingredients.findAll();
    }

    @CacheEvict(cacheNames = "ingredientCatalog", allEntries = true)
    public void evict() {
        // 仅用于触发缓存失效
    }
}
