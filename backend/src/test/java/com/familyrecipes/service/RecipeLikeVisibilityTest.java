package com.familyrecipes.service;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.RecipeMapper;
import com.familyrecipes.mapper.UserRecipeLikeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class RecipeLikeVisibilityTest {

  @Test
  void markingFamilyMemberLikesAutomaticallyGrantsReadVisibilityAndSharesWithCommonFamilyGroup() {
    UserRecipeLikeMapper likes = mock(UserRecipeLikeMapper.class);
    RecipeMapper recipes = mock(RecipeMapper.class);
    RecipeAccessService access = mock(RecipeAccessService.class);
    JdbcTemplate db = mock(JdbcTemplate.class);

    when(likes.sharedGroups(10L, 20L)).thenReturn(1);
    when(likes.insert(20L, 500L)).thenReturn(1);

    Recipe personalOrPrivateRecipe = new Recipe();
    personalOrPrivateRecipe.setId(500L);
    personalOrPrivateRecipe.setCreatorId(10L);
    personalOrPrivateRecipe.setVisibility("private");
    personalOrPrivateRecipe.setOwnerGroupId(101L); // 创建者的私人群
    personalOrPrivateRecipe.setSharedGroupIds("[]");
    when(recipes.findById(500L)).thenReturn(personalOrPrivateRecipe);
    when(db.queryForList(contains("COALESCE(gc.personal, 0) = 0"), eq(Long.class), eq(10L), eq(20L)))
        .thenReturn(List.of(888L));

    RecipeLikeService svc = new RecipeLikeService();
    ReflectionTestUtils.setField(svc, "likes", likes);
    ReflectionTestUtils.setField(svc, "recipes", recipes);
    ReflectionTestUtils.setField(svc, "access", access);
    ReflectionTestUtils.setField(svc, "db", db);
    ReflectionTestUtils.setField(svc, "json", new ObjectMapper());

    svc.toggleFor(10L, 500L, 20L, true);

    verify(db)
        .update(
            "INSERT IGNORE INTO recipe_user_share(recipe_id, from_user, to_user) VALUES(?, ?, ?)",
            500L,
            10L,
            20L);
    verify(db)
        .update(
            "UPDATE recipe SET visibility = 'group', owner_group_id = ?, shared_group_ids = ? WHERE id = ?",
            101L,
            "[888]",
            500L);
  }
}
