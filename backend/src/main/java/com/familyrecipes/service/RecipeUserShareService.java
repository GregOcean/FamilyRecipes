package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.mapper.RecipeMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/** 直接把一道菜谱分享给某位好友，无需建群、也不依赖外部链接。 */
@Service
public class RecipeUserShareService {
    @Autowired RecipeAccessService access;
    @Autowired RecipeMapper recipes;
    @Autowired FriendshipService friendships;
    @Autowired JdbcTemplate db;

    @Transactional
    public Map<String, Object> share(Long id, Long from, Long to) {
        if (to == null) throw new ApiException(400, "请选择要分享的好友");
        if (to.equals(from)) throw new ApiException(400, "不能分享给自己");
        access.requireRead(id, from);
        if (!friendships.isFriend(from, to)) throw new ApiException(403, "只能分享给好友，请先在好友页添加对方");
        var recipe = recipes.findById(id);
        if (recipe == null) throw new ApiException(404, "菜谱不存在");
        db.update("INSERT IGNORE INTO recipe_user_share(recipe_id,from_user,to_user) VALUES(?,?,?)", id, from, to);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("recipe_id", id);
        result.put("to_user", to);
        return result;
    }
}
