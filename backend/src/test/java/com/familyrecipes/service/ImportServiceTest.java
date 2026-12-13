package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.mapper.GroupChatMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportServiceTest {

    @Test
    void deleteBatchSoftDeletesRecipesRevokesSharesAndRemovesBatchHistory() {
        JdbcTemplate db = Mockito.mock(JdbcTemplate.class);
        ImportService service = new ImportService(
            db,
            Mockito.mock(RecipeService.class),
            Mockito.mock(FridgeService.class),
            Mockito.mock(KitchenService.class),
            Mockito.mock(GroupChatMapper.class),
            new ImportParser()
        );

        when(db.queryForObject(contains("FROM import_history"), eq(Integer.class), eq(7L), eq("batch-1")))
            .thenReturn(3);
        when(db.queryForList(contains("SELECT DISTINCT r.id"), eq(Long.class), eq(7L), eq("batch-1"), eq(7L)))
            .thenReturn(List.of(101L, 102L));
        when(db.update(startsWith("UPDATE recipe SET deleted_at=NOW()"), any(Object[].class)))
            .thenReturn(2);
        when(db.update(startsWith("DELETE FROM import_history"), eq(7L), eq("batch-1")))
            .thenReturn(3);

        var res = service.deleteBatch(7L, "batch-1");
        assertEquals("batch-1", res.batchId());
        assertEquals(2, res.deletedRecipes());
        assertEquals(3, res.deletedRecords());
        assertEquals(List.of(101L, 102L), res.recipeIds());

        verify(db).update(startsWith("UPDATE recipe SET deleted_at=NOW()"), any(Object[].class));
        verify(db).update(startsWith("UPDATE recipe_share SET revoked_at=NOW()"), any(Object[].class));
        verify(db).update(startsWith("DELETE FROM import_history"), eq(7L), eq("batch-1"));
    }

    @Test
    void deleteBatchRejectsBlankOrMissingBatch() {
        JdbcTemplate db = Mockito.mock(JdbcTemplate.class);
        ImportService service = new ImportService(
            db,
            Mockito.mock(RecipeService.class),
            Mockito.mock(FridgeService.class),
            Mockito.mock(KitchenService.class),
            Mockito.mock(GroupChatMapper.class),
            new ImportParser()
        );

        assertThrows(ApiException.class, () -> service.deleteBatch(7L, " "));
        when(db.queryForObject(contains("FROM import_history"), eq(Integer.class), eq(7L), eq("missing")))
            .thenReturn(0);
        var notFound = assertThrows(ApiException.class, () -> service.deleteBatch(7L, "missing"));
        assertEquals(404, notFound.getStatus());
    }
}
