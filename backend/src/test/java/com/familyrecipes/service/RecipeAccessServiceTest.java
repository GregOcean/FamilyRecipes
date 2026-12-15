package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.Recipe;
import com.familyrecipes.mapper.FriendshipMapper;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.mapper.RecipeMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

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

    @Test
    void restaurantLinksAreHiddenFromPublicAndStrangersEvenWhenRecipeIsPublic() {
        FriendshipMapper friendships = Mockito.mock(FriendshipMapper.class);
        GroupChatMapper groups = Mockito.mock(GroupChatMapper.class);
        RecipeMapper recipeMapper = Mockito.mock(RecipeMapper.class);
        access.setSocialMappers(friendships, groups);
        access.setRecipeMapper(recipeMapper);

        Recipe publicRecipe = new Recipe();
        publicRecipe.setId(10L);
        publicRecipe.setCreatorId(100L);
        publicRecipe.setVisibility("public");

        when(friendships.isFriend(100L, 200L)).thenReturn(true);
        when(groups.sharesAnyGroup(100L, 300L)).thenReturn(true);
        when(recipeMapper.isActivelySharedTo(10L, 400L)).thenReturn(true);
        when(friendships.isFriend(100L, 999L)).thenReturn(false);
        when(groups.sharesAnyGroup(100L, 999L)).thenReturn(false);
        when(recipeMapper.isActivelySharedTo(10L, 999L)).thenReturn(false);

        // Anonymous viewer cannot see restaurant links on public recipe
        assertFalse(access.canViewRestaurantLinks(publicRecipe, null));
        // Stranger logged-in user cannot see restaurant links on public recipe
        assertFalse(access.canViewRestaurantLinks(publicRecipe, 999L));
        // Creator can see
        assertTrue(access.canViewRestaurantLinks(publicRecipe, 100L));
        // Accepted friend can see
        assertTrue(access.canViewRestaurantLinks(publicRecipe, 200L));
        // Common group member can see
        assertTrue(access.canViewRestaurantLinks(publicRecipe, 300L));
        // User who received the recipe via active share (direct/chat/meal share) can see
        assertTrue(access.canViewRestaurantLinks(publicRecipe, 400L));
    }
}
