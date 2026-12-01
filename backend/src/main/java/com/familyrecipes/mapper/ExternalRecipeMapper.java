package com.familyrecipes.mapper;

import com.familyrecipes.entity.ExternalRecipe;
import org.apache.ibatis.annotations.*;
import java.util.List;

/**
 * 外链食谱Mapper
 */
@Mapper
public interface ExternalRecipeMapper {

    @Select("SELECT * FROM external_recipe WHERE recipe_id = #{recipeId} ORDER BY sort_order, id")
    List<ExternalRecipe> findByRecipeId(Long recipeId);

    @Insert("INSERT INTO external_recipe(recipe_id, title, url, source, thumbnail, added_by, notes, sort_order) " +
            "VALUES(#{recipeId}, #{title}, #{url}, #{source}, #{thumbnail}, #{addedBy}, #{notes}, #{sortOrder})")
    int insert(ExternalRecipe externalRecipe);

    @Select("SELECT * FROM external_recipe WHERE id = #{id} AND recipe_id = #{recipeId}")
    ExternalRecipe findOwned(Long id, Long recipeId);

    @Update("UPDATE external_recipe SET notes = #{notes} WHERE id = #{id} AND recipe_id = #{recipeId}")
    int updateNotes(Long id, Long recipeId, String notes);

    @Delete("DELETE FROM external_recipe WHERE id = #{id}")
    int delete(Long id);
    
    @Delete("DELETE FROM external_recipe WHERE recipe_id = #{recipeId} ORDER BY sort_order, id")
    int deleteByRecipeId(Long recipeId);
}

