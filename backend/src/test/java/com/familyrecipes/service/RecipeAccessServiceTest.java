package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Recipe;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecipeAccessServiceTest {
    private final RecipeAccessService access = new RecipeAccessService();

    @Test
    void privateIsAllowedAndClearsGroupSharing() {
        Recipe recipe = new Recipe();
        recipe.setName("Only me");
        recipe.setVisibility("private");
        recipe.setSharedGroupIds("[1,2]");

        access.validateSharing(recipe);

        assertEquals("private", recipe.getVisibility());
        assertEquals("[]", recipe.getSharedGroupIds());
    }

    @Test
    void unknownVisibilityIsRejected() {
        Recipe recipe = new Recipe();
        recipe.setName("Bad visibility");
        recipe.setVisibility("friends");

        assertThrows(ApiException.class, () -> access.validateSharing(recipe));
    }
}
