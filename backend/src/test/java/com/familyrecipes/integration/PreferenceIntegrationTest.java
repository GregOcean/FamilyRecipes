package com.familyrecipes.integration;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.service.PreferenceService;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "FOUNDATION_DB_TEST", matches = "true")
class PreferenceIntegrationTest {
  @Autowired JdbcTemplate db;
  @Autowired PreferenceService preferences;
  long owner, outsider, recipe;

  long user() {
    db.update(
        "INSERT INTO user(email,password,username) VALUES(?,?,?)",
        UUID.randomUUID() + "@test.example",
        "irrelevant",
        UUID.randomUUID().toString());
    return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  @BeforeEach
  void setup() {
    owner = user();
    outsider = user();
    db.update(
        "INSERT INTO recipe(name,description,creator_id,visibility) VALUES('测试菜','',?,'public')",
        owner);
    recipe = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private PreferenceService.Request request(String kind) {
    var body = new PreferenceService.Request();
    body.kind = kind;
    body.ingredientName = "香菜";
    body.note = "只放一点点";
    body.recipeId = recipe;
    return body;
  }

  @Test
  void savesLikesNotesAndRecipeLinksAndDeduplicatesIngredient() {
    var first = preferences.save(request("like"), null, owner);
    assertEquals("LIKE", first.kind());
    assertEquals("香菜", first.ingredientName());
    assertEquals("测试菜", first.recipeName());
    assertEquals(recipe, first.recipeId());

    var second = preferences.save(request("LIKE"), null, owner);
    assertEquals(first.id(), second.id());
    assertEquals(1, preferences.list(owner).size());

    var text = new PreferenceService.Request();
    text.kind = "AVOID";
    text.note = "太甜的菜不喜欢";
    var note = preferences.save(text, null, owner);
    assertEquals("AVOID", note.kind());
    assertTrue(note.ingredientName().isEmpty());
    assertEquals(2, preferences.list(owner).size());

    var edited = new PreferenceService.Request();
    edited.kind = "AVOID";
    edited.ingredientName = "香菜";
    edited.note = "完全不吃";
    var updated = preferences.save(edited, first.id(), owner);
    assertEquals("AVOID", updated.kind());
    assertEquals("完全不吃", updated.note());

    preferences.delete(first.id(), owner);
    assertEquals(1, preferences.list(owner).size());
  }

  @Test
  void rejectsBadInputAndKeepsPreferencesPrivate() {
    var badKind = request("MAYBE");
    assertThrows(ApiException.class, () -> preferences.save(badKind, null, owner));

    var empty = new PreferenceService.Request();
    assertThrows(ApiException.class, () -> preferences.save(empty, null, owner));

    var longNote = request("LIKE");
    longNote.note = "x".repeat(501);
    assertThrows(ApiException.class, () -> preferences.save(longNote, null, owner));

    var mine = preferences.save(request("LIKE"), null, owner);
    assertTrue(preferences.list(outsider).isEmpty());
    assertThrows(ApiException.class, () -> preferences.delete(mine.id(), outsider));

    db.update("UPDATE recipe SET visibility='private' WHERE id=?", recipe);
    assertThrows(ApiException.class, () -> preferences.save(request("LIKE"), null, outsider));
  }
}
