package com.familyrecipes.mapper;

import com.familyrecipes.entity.User;
import org.apache.ibatis.annotations.*;

import java.util.Collection;
import java.util.List;

/**
 * 用户Mapper
 */
@Mapper
public interface UserMapper {

    @Select("SELECT id FROM user WHERE id = #{id} FOR UPDATE")
    Long lockId(Long id);

    @Select("SELECT * FROM user WHERE id = #{id}")
    User findById(Long id);

    @Select("<script>SELECT * FROM user WHERE id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>" +
            "</script>")
    List<User> findByIds(@Param("ids") Collection<Long> ids);

    @Select("SELECT * FROM user WHERE email = #{email}")
    User findByEmail(String email);

    @Select("SELECT * FROM user WHERE username = #{username} ORDER BY id")
    java.util.List<User> findByUsername(String username);

    @Insert("INSERT INTO user(email, password, username, avatar) " +
            "VALUES(#{email}, #{password}, #{username}, #{avatar})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Update("UPDATE user SET username=#{username}, avatar=#{avatar} WHERE id=#{id}")
    int update(User user);

    @Update("UPDATE user SET password=#{password} WHERE id=#{id}")
    int updatePassword(@Param("id") Long id, @Param("password") String password);
}

