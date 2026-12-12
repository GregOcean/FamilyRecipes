package com.familyrecipes.mapper;

import com.familyrecipes.entity.RestaurantLink;
import org.apache.ibatis.annotations.*;
import java.util.List;

/**
 * 菜谱外部饭店/外卖链接 Mapper
 */
@Mapper
public interface RestaurantLinkMapper {

    @Select("SELECT * FROM recipe_restaurant_link WHERE recipe_id = #{recipeId} ORDER BY sort_order, id")
    List<RestaurantLink> findByRecipeId(@Param("recipeId") Long recipeId);

    @Insert("INSERT INTO recipe_restaurant_link(recipe_id, title, url, source, added_by, notes, sort_order) " +
            "VALUES(#{recipeId}, #{title}, #{url}, #{source}, #{addedBy}, #{notes}, #{sortOrder})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(RestaurantLink link);

    @Select("SELECT * FROM recipe_restaurant_link WHERE id = #{id} AND recipe_id = #{recipeId}")
    RestaurantLink findOwned(@Param("id") Long id, @Param("recipeId") Long recipeId);

    @Update("UPDATE recipe_restaurant_link SET notes = #{notes} WHERE id = #{id} AND recipe_id = #{recipeId}")
    int updateNotes(@Param("id") Long id, @Param("recipeId") Long recipeId, @Param("notes") String notes);

    @Delete("DELETE FROM recipe_restaurant_link WHERE id = #{id}")
    int delete(@Param("id") Long id);

    @Delete("DELETE FROM recipe_restaurant_link WHERE recipe_id = #{recipeId} ORDER BY sort_order, id")
    int deleteByRecipeId(@Param("recipeId") Long recipeId);
}
