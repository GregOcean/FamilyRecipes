package com.familyrecipes.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import com.familyrecipes.service.RecipeLikeService.GroupLikeMember;

/** 菜谱“喜欢”关系，和五角星收藏 user_favorite 分开。 */
@Mapper
public interface UserRecipeLikeMapper {
  @Select("SELECT recipe_id FROM user_recipe_like WHERE user_id=#{userId}")
  List<Long> findRecipeIdsByUserId(@Param("userId") Long userId);

  @Select("<script>SELECT recipe_id FROM user_recipe_like WHERE user_id=#{userId} AND recipe_id IN "
      + "<foreach collection='recipeIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
  List<Long> findRecipeIdsByUserAndRecipeIds(
      @Param("userId") Long userId, @Param("recipeIds") List<Long> recipeIds);

  @Insert("INSERT IGNORE INTO user_recipe_like(user_id,recipe_id) VALUES(#{userId},#{recipeId})")
  int insert(@Param("userId") Long userId, @Param("recipeId") Long recipeId);

  @Delete("DELETE FROM user_recipe_like WHERE user_id=#{userId} AND recipe_id=#{recipeId}")
  int delete(@Param("userId") Long userId, @Param("recipeId") Long recipeId);

  @Select("SELECT COUNT(*) FROM user_recipe_like WHERE user_id=#{userId} AND recipe_id=#{recipeId}")
  int exists(@Param("userId") Long userId, @Param("recipeId") Long recipeId);

  @Select("SELECT u.id,u.username,u.avatar,gm.nickname,COUNT(DISTINCT r.id) like_count "
      + "FROM user_recipe_like l JOIN recipe r ON r.id=l.recipe_id "
      + "JOIN user u ON u.id=l.user_id "
      + "JOIN group_member gm ON gm.user_id=l.user_id AND gm.group_id=#{groupId} "
      + "WHERE r.deleted_at IS NULL AND " + RecipeMapper.VISIBLE + " "
      + "GROUP BY u.id,u.username,u.avatar,gm.nickname "
      + "ORDER BY like_count DESC,u.username")
  @Results({
    @Result(property = "id", column = "id"),
    @Result(property = "username", column = "username"),
    @Result(property = "avatar", column = "avatar"),
    @Result(property = "nickname", column = "nickname"),
    @Result(property = "likeCount", column = "like_count")
  })
  List<GroupLikeMember> groupMembers(@Param("groupId") Long groupId, @Param("viewerId") Long viewerId);
}
