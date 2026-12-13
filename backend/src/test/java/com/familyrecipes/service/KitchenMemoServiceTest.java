package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Kitchen;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

class KitchenMemoServiceTest {
  @Test
  void validatesMemoLengthAndNormalizesPenKey() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    KitchenService kitchens = mock(KitchenService.class);
    when(kitchens.requireMember(10L, 1L)).thenReturn(new Kitchen());

    KitchenMemoService svc = new KitchenMemoService();
    ReflectionTestUtils.setField(svc, "db", db);
    ReflectionTestUtils.setField(svc, "kitchens", kitchens);

    when(db.update(startsWith("UPDATE kitchen_memo"), any(), any(), any(), any(), eq(10L)))
        .thenReturn(0);
    when(db.update(startsWith("INSERT INTO kitchen_memo"), eq(10L), any(), any(), any(), eq(1L)))
        .thenReturn(1);
    when(db.query(anyString(), any(RowMapper.class), eq(10L)))
        .thenReturn(
            List.of(
                Map.of(
                    "kitchen_id", 10L,
                    "content", "买酱油",
                    "spans_json", "[]",
                    "pen_key", "terracotta")));

    Map<String, Object> saved = svc.save(10L, 1L, "买酱油", "", "unknown_pen");
    verify(db)
        .update(
            startsWith("INSERT INTO kitchen_memo"),
            eq(10L),
            eq("买酱油"),
            eq("[]"),
            eq("charcoal"),
            eq(1L));
    assertEquals("买酱油", saved.get("content"));

    assertThrows(ApiException.class, () -> svc.save(10L, 1L, "a".repeat(4001), "[]", "charcoal"));
  }

  @Test
  void notifiesSharedFamilyGroupOnlyWhenMemoTextActuallyChanges() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    KitchenService kitchens = mock(KitchenService.class);
    MessageService messages = mock(MessageService.class);
    Kitchen sharedKitchen = new Kitchen();
    sharedKitchen.setId(10L);
    sharedKitchen.setGroupId(99L);
    when(kitchens.requireMember(10L, 2L)).thenReturn(sharedKitchen);

    KitchenMemoService svc = new KitchenMemoService();
    ReflectionTestUtils.setField(svc, "db", db);
    ReflectionTestUtils.setField(svc, "kitchens", kitchens);
    ReflectionTestUtils.setField(svc, "messages", messages);

    when(db.queryForList("SELECT content FROM kitchen_memo WHERE kitchen_id=?", String.class, 10L))
        .thenReturn(List.of("旧留言"));
    when(db.update(startsWith("UPDATE kitchen_memo"), any(), any(), any(), any(), eq(10L)))
        .thenReturn(1);
    when(db.queryForObject("SELECT COALESCE(personal, 0) FROM group_chat WHERE id = ?", Integer.class, 99L))
        .thenReturn(0);
    when(db.queryForList(startsWith("SELECT COALESCE(NULLIF(TRIM(gm.nickname)"), eq(String.class), eq(99L), eq(2L)))
        .thenReturn(List.of("妈妈"));
    when(db.queryForList(startsWith("SELECT id FROM message"), eq(Long.class), eq(99L), eq(2L), any(), anyString()))
        .thenReturn(List.of());
    when(db.query(anyString(), any(RowMapper.class), eq(10L)))
        .thenReturn(List.of(Map.of("kitchen_id", 10L, "content", "泡香菇，买牛奶", "spans_json", "[]", "pen_key", "charcoal")));

    svc.save(10L, 2L, "泡香菇，买牛奶", "[]", "charcoal");
    verify(messages)
        .sendMessage(
            eq(99L),
            eq(2L),
            argThat(body -> body.contains("妈妈 更新了冰箱留言") && body.contains("泡香菇，买牛奶") && body.endsWith("familyrecipes://memo/10")),
            eq(com.familyrecipes.model.Message.MessageType.text),
            isNull());

    // 内容未变（仅前后空格差异）时不重复发送通知
    clearInvocations(messages);
    when(db.queryForList("SELECT content FROM kitchen_memo WHERE kitchen_id=?", String.class, 10L))
        .thenReturn(List.of("泡香菇，买牛奶"));
    svc.save(10L, 2L, "  泡香菇，买牛奶  ", "[]", "forest");
    verifyNoInteractions(messages);
  }
}
