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
  long owner, outsider, family, recipe, homeGroup, otherGroup;

  long user() {
    db.update(
        "INSERT INTO user(email,password,username) VALUES(?,?,?)",
        UUID.randomUUID() + "@test.example",
        "irrelevant",
        UUID.randomUUID().toString());
    return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  long group(long creator, long... members) {
    db.update(
        "INSERT INTO group_chat(name,creator_id,manager_id,member_count) VALUES(?,?,?,?)",
        "测试家庭" + UUID.randomUUID().toString().substring(0, 4),
        creator,
        creator,
        members.length + 1);
    long id = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    db.update("INSERT INTO group_member(group_id,user_id,role) VALUES(?,?,'manager')", id, creator);
    for (long member : members) {
      db.update("INSERT INTO group_member(group_id,user_id,role) VALUES(?,?,'member')", id, member);
    }
    return id;
  }

  @BeforeEach
  void setup() {
    owner = user();
    outsider = user();
    family = user();
    homeGroup = group(owner, family);
    otherGroup = group(owner, outsider);
    db.update(
        "INSERT INTO recipe(name,description,creator_id,visibility,owner_group_id) VALUES('测试菜','',?,'group',?)",
        owner,
        homeGroup);
    recipe = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
  }

  private long dish(long creator, long group, String name) {
    db.update(
        "INSERT INTO recipe(name,description,creator_id,visibility,owner_group_id) VALUES(?,'',?,'group',?)",
        name,
        creator,
        group);
    return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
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

  @Test
  void sharesOnlyInsideCommonAndRecipeRelatedGroups() {
    var linked = preferences.save(request("LIKE"), null, owner);
    var general = new PreferenceService.Request();
    general.kind = "AVOID";
    general.note = "不吃太甜";
    var generalNote = preferences.save(general, null, owner);

    var familyView = preferences.sharedProfile(owner, family);
    assertEquals(2, familyView.preferences().size());
    assertTrue(familyView.sharedGroups().size() >= 1);
    assertThrows(ApiException.class, () -> preferences.sharedProfile(owner, user()));

    var otherFamilyView = preferences.sharedProfile(owner, outsider);
    assertEquals(1, otherFamilyView.preferences().size());
    assertEquals(generalNote.id(), otherFamilyView.preferences().get(0).id());
    assertFalse(
        otherFamilyView.preferences().stream().anyMatch(p -> p.recipeId() != null && p.recipeId().equals(recipe)));

    var recipeView = preferences.forRecipe(recipe, family);
    assertEquals(2, recipeView.size());
    assertTrue(recipeView.stream().anyMatch(p -> p.id().equals(linked.id())));
    assertThrows(ApiException.class, () -> preferences.forRecipe(recipe, outsider));

    db.update("UPDATE recipe SET visibility='public' WHERE id=?", recipe);
    assertTrue(preferences.forRecipe(recipe, outsider).isEmpty());
  }

  @Test
  void sharesRecipeReactionsAndTagsOnlyInsideTheSameGroup() {
    long otherDish = dish(owner, otherGroup, "另一道菜");
    db.update("INSERT INTO user_favorite(user_id,recipe_id) VALUES(?,?)", owner, recipe);
    db.update("INSERT INTO user_dislike(user_id,recipe_id) VALUES(?,?)", owner, otherDish);

    var familyView = preferences.sharedProfile(owner, family);
    assertEquals(1, familyView.reactions().favorites().size());
    assertEquals(recipe, familyView.reactions().favorites().get(0).id());
    assertTrue(familyView.reactions().disliked().isEmpty());

    var outsiderView = preferences.sharedProfile(owner, outsider);
    assertTrue(outsiderView.reactions().favorites().isEmpty());
    assertEquals(1, outsiderView.reactions().disliked().size());
    assertEquals(otherDish, outsiderView.reactions().disliked().get(0).id());

    var own = preferences.profileExtras(owner);
    assertEquals(1, own.reactions().favorites().size());
    assertEquals(1, own.reactions().disliked().size());

    var tag = preferences.addTag(owner, homeGroup, "很会照顾人", family);
    assertEquals("很会照顾人", tag.text());
    assertEquals(1, preferences.sharedProfile(owner, family).tags().size());
    assertEquals(1, preferences.profileExtras(owner).tags().size());
    assertEquals(1, db.queryForObject(
        "SELECT COUNT(*) FROM user_tag_notification WHERE recipient_id=? AND tag_id=?",
        Integer.class, owner, tag.id()));
    var selfTag = preferences.addTag(owner, homeGroup, "爱吃辣", owner);
    assertEquals("爱吃辣", selfTag.text());
    assertEquals(0, db.queryForObject(
        "SELECT COUNT(*) FROM user_tag_notification WHERE recipient_id=? AND tag_id=?",
        Integer.class, owner, selfTag.id()));
    assertEquals(2, preferences.profileExtras(owner).tags().size());
    assertEquals(2, preferences.sharedProfile(owner, family).tags().size());
    assertEquals(2, preferences.profileExtras(owner).groups().size());
    var duplicate = preferences.addTag(owner, homeGroup, "很会照顾人", family);
    assertEquals(tag.id(), duplicate.id());
    assertThrows(ApiException.class, () -> preferences.addTag(owner, homeGroup, "一二三四五六七八九十甲", family));
    assertThrows(ApiException.class, () -> preferences.addTag(outsider, homeGroup, "不是一家人", family));

    var outsiderTags = preferences.sharedProfile(owner, outsider).tags();
    assertTrue(outsiderTags.stream().noneMatch(t -> t.id().equals(tag.id())));
    preferences.deleteTag(tag.id(), owner);
    assertEquals(1, preferences.sharedProfile(owner, family).tags().size());
    assertEquals(0, db.queryForObject(
        "SELECT COUNT(*) FROM user_tag_notification WHERE tag_id=?",
        Integer.class, tag.id()));
  }
}
