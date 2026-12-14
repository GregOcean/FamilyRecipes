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

  @Test
  void browseSupportsMultiMemberUnionAndIntersectionLikeFiltering() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    KitchenService kitchens = mock(KitchenService.class);
    RecipeLikeService likes = mock(RecipeLikeService.class);
    com.familyrecipes.entity.Kitchen k = new com.familyrecipes.entity.Kitchen();
    k.setId(5L);
    when(kitchens.requireMember(5L, 10L)).thenReturn(k);
    when(db.queryForObject(startsWith("SELECT COUNT(*) FROM recipe r WHERE"), eq(Long.class), any(Object[].class)))
        .thenReturn(0L);
    when(db.queryForList(startsWith("SELECT r.id FROM recipe r WHERE"), eq(Long.class), any(Object[].class)))
        .thenReturn(List.of());

    RecipeWorkflowService workflow = new RecipeWorkflowService();
    ReflectionTestUtils.setField(workflow, "db", db);
    ReflectionTestUtils.setField(workflow, "kitchens", kitchens);
    ReflectionTestUtils.setField(workflow, "likes", likes);

    // 1. 并集（any）：生成单条 IN (?,?) 子句
    workflow.browse(
        10L, 5L, "discovery", "all", "", "", null, null, false, "0", 1,
        "", "", "", "", "", "", null, "20,30", "any", "", false);
    verify(likes).validateLikedBy(5L, 20L, 10L);
    verify(likes).validateLikedBy(5L, 30L, 10L);
    verify(db)
        .queryForObject(
            argThat(sql -> sql.contains("l.user_id IN (?,?)")),
            eq(Long.class),
            any(Object[].class));

    // 2. 交集（all）：为每位勾选成员生成独立的 EXISTS 子句
    clearInvocations(db);
    workflow.browse(
        10L, 5L, "discovery", "all", "", "", null, null, false, "0", 1,
        "", "", "", "", "", "", null, "20,30", "all", "", false);
    verify(db)
        .queryForObject(
            argThat(sql -> {
              String marker = "SELECT 1 FROM user_recipe_like l WHERE l.recipe_id=r.id AND l.user_id=?";
              int first = sql.indexOf(marker);
              return first >= 0 && sql.indexOf(marker, first + marker.length()) > first;
            }),
            eq(Long.class),
            any(Object[].class));
  }

  @Test
  void findSimilarForEditorStripsModifiersAndMatchesSynonyms() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    RecipeWorkflowService workflow = new RecipeWorkflowService();
    ReflectionTestUtils.setField(workflow, "db", db);

    // 输入小于2字直接返回空，不查库
    org.junit.jupiter.api.Assertions.assertTrue(workflow.findSimilarForEditor(10L, "肉", null).isEmpty());
    verifyNoInteractions(db);

    when(db.query(startsWith("SELECT r.id, r.name"), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
        .thenReturn(List.of());
    workflow.findSimilarForEditor(10L, "家常西红柿炒鸡蛋", null);
    org.mockito.ArgumentCaptor<Object[]> varargCaptor = org.mockito.ArgumentCaptor.forClass(Object[].class);
    verify(db)
        .query(
            startsWith("SELECT r.id, r.name"),
            any(org.springframework.jdbc.core.RowMapper.class),
            varargCaptor.capture());
    List<Object> captured = java.util.Arrays.asList(varargCaptor.getValue());
    org.junit.jupiter.api.Assertions.assertTrue(captured.contains("%西红柿炒鸡蛋%"));
    org.junit.jupiter.api.Assertions.assertTrue(captured.contains("%番茄炒蛋%"));
  }
}
