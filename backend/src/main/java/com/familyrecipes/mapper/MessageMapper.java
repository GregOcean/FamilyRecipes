package com.familyrecipes.mapper;

import com.familyrecipes.model.Message;
import com.familyrecipes.model.UserReadPosition;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

/**
 * 消息Mapper
 */
@Mapper
public interface MessageMapper {
    /** 撤回：清空正文并记下时间，行本身保留，保证顺序与未读数不变。 */
    @Update("UPDATE message SET content='', recalled_at=NOW() WHERE id=#{id} AND recalled_at IS NULL"
        + " AND created_at >= NOW() - INTERVAL 120 SECOND")
    int recall(Long id);

    @Select("SELECT m.*, u.id AS 'sender.id', u.username AS 'sender.username', u.avatar AS 'sender.avatar' " +
        "FROM message m JOIN group_member gm ON gm.group_id=m.group_id AND gm.user_id=#{userId} " +
        "LEFT JOIN user u ON u.id=m.sender_id WHERE m.message_type='text' " +
        "AND LOCATE(LOWER(#{query}),LOWER(m.content))>0 AND m.id < #{beforeId} ORDER BY m.id DESC LIMIT 51")
    @ResultMap("messageWithSender")
    List<Message> search(@Param("userId") Long userId,@Param("query") String query,@Param("beforeId") Long beforeId);

    @Select("SELECT m.*, u.id AS 'sender.id', u.username AS 'sender.username', u.avatar AS 'sender.avatar' FROM message m LEFT JOIN user u ON u.id=m.sender_id WHERE m.id=#{id}")
    @ResultMap("messageWithSender")
    Message findById(Long id);

    
    @Select("SELECT m.*, u.id AS 'sender.id', u.username AS 'sender.username', u.avatar AS 'sender.avatar' FROM message m LEFT JOIN user u ON u.id=m.sender_id WHERE m.group_id=#{groupId} AND m.id>#{afterId} ORDER BY m.id LIMIT #{limit}")
    @ResultMap("messageWithSender")
    List<Message> after(@Param("groupId") Long groupId,@Param("afterId") Long afterId,@Param("limit") int limit);
    @Select("SELECT m.*, u.id AS 'sender.id', u.username AS 'sender.username', u.avatar AS 'sender.avatar' FROM message m LEFT JOIN user u ON u.id=m.sender_id WHERE m.group_id=#{groupId} AND m.id<#{beforeId} ORDER BY m.id DESC LIMIT #{limit}")
    @ResultMap("messageWithSender")
    List<Message> history(@Param("groupId") Long groupId,@Param("beforeId") Long beforeId,@Param("limit") int limit);

    @Select("SELECT id FROM message WHERE sender_id=#{senderId} AND client_message_id=#{clientId}")
    Long findClient(@Param("senderId") Long senderId,@Param("clientId") String clientId);

    /**
     * 发送消息
     */
    @Insert("INSERT INTO message (group_id, sender_id, content, message_type, client_message_id) " +
            "VALUES (#{groupId}, #{senderId}, #{content}, #{messageType}, #{clientMessageId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertMessage(Message message);
    
    /**
     * 获取群组消息列表（分页）
     */
    @Select("SELECT m.*, " +
            "u.id as 'sender.id', u.username as 'sender.username', " +
            "u.avatar as 'sender.avatar' " +
            "FROM message m " +
            "LEFT JOIN user u ON m.sender_id = u.id " +
            "WHERE m.group_id = #{groupId} " +
            "ORDER BY m.created_at DESC, m.id DESC " +
            "LIMIT #{limit} OFFSET #{offset}")
    @Results(id = "messageWithSender", value = {
        @Result(property = "id", column = "id"),
        @Result(property = "groupId", column = "group_id"),
        @Result(property = "senderId", column = "sender_id"),
        @Result(property = "content", column = "content"),
        @Result(property = "clientMessageId", column = "client_message_id"),
        @Result(property = "messageType", column = "message_type"),
        @Result(property = "createdAt", column = "created_at"),
        @Result(property = "recalledAt", column = "recalled_at"),
        @Result(property = "sender.id", column = "sender.id"),
        @Result(property = "sender.username", column = "sender.username"),
        @Result(property = "sender.avatar", column = "sender.avatar")
    })
    List<Message> getMessages(@Param("groupId") Long groupId, 
                              @Param("offset") int offset, 
                              @Param("limit") int limit);
    
    /**
     * 获取群组最后一条消息
     */
    @Select("SELECT m.*, " +
            "u.id as 'sender.id', u.username as 'sender.username', " +
            "u.avatar as 'sender.avatar' " +
            "FROM message m " +
            "LEFT JOIN user u ON m.sender_id = u.id " +
            "WHERE m.group_id = #{groupId} " +
            "ORDER BY m.created_at DESC, m.id DESC " +
            "LIMIT 1")
    @Results({
        @Result(property = "id", column = "id"),
        @Result(property = "groupId", column = "group_id"),
        @Result(property = "senderId", column = "sender_id"),
        @Result(property = "content", column = "content"),
        @Result(property = "clientMessageId", column = "client_message_id"),
        @Result(property = "messageType", column = "message_type"),
        @Result(property = "createdAt", column = "created_at"),
        @Result(property = "recalledAt", column = "recalled_at"),
        @Result(property = "sender.id", column = "sender.id"),
        @Result(property = "sender.username", column = "sender.username"),
        @Result(property = "sender.avatar", column = "sender.avatar")
    })
    Message getLastMessage(@Param("groupId") Long groupId);

    /**
     * 群列表批量查询：每个群的最后一条消息（一次查询替代 N+1）。
     */
    @Select("<script>" +
            "SELECT m.*, u.id as 'sender.id', u.username as 'sender.username', u.avatar as 'sender.avatar' " +
            "FROM message m " +
            "JOIN (SELECT group_id, MAX(id) AS max_id FROM message " +
            "      WHERE group_id IN <foreach collection='groupIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "      GROUP BY group_id) latest ON latest.max_id = m.id " +
            "LEFT JOIN user u ON m.sender_id = u.id" +
            "</script>")
    @ResultMap("messageWithSender")
    List<Message> findLastMessages(@Param("groupIds") List<Long> groupIds);

    /**
     * 群列表批量查询：每个群的未读数。
     */
    @Select("<script>" +
            "SELECT m.group_id AS group_id, COUNT(*) AS unread_count " +
            "FROM message m " +
            "LEFT JOIN user_read_position urp ON urp.group_id = m.group_id AND urp.user_id = #{userId} " +
            "WHERE m.group_id IN <foreach collection='groupIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "AND (urp.last_read_message_id IS NULL OR m.id > urp.last_read_message_id) " +
            "AND m.sender_id != #{userId} " +
            "GROUP BY m.group_id" +
            "</script>")
    List<Map<String, Object>> findUnreadCounts(@Param("userId") Long userId, @Param("groupIds") List<Long> groupIds);

    /**
     * 群列表批量查询：当前用户在各群的已读位置。
     */
    @Select("<script>" +
            "SELECT * FROM user_read_position WHERE user_id = #{userId} " +
            "AND group_id IN <foreach collection='groupIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>" +
            "</script>")
    List<UserReadPosition> findReadPositions(@Param("userId") Long userId, @Param("groupIds") List<Long> groupIds);
    
    /**
     * 获取用户在群组的读取位置
     */
    @Select("SELECT * FROM user_read_position WHERE user_id = #{userId} AND group_id = #{groupId}")
    UserReadPosition getReadPosition(@Param("userId") Long userId, @Param("groupId") Long groupId);
    
    /**
     * 更新用户读取位置
     */
    @Insert("INSERT INTO user_read_position (user_id, group_id, last_read_message_id) " +
            "VALUES (#{userId}, #{groupId}, #{lastReadMessageId}) " +
            "ON DUPLICATE KEY UPDATE last_read_message_id = GREATEST(COALESCE(last_read_message_id, 0), #{lastReadMessageId}), " +
            "last_read_at = CURRENT_TIMESTAMP")
    int updateReadPosition(UserReadPosition position);
    
    /**
     * 获取未读消息数
     */
    @Select("SELECT COUNT(*) FROM message m " +
            "LEFT JOIN user_read_position urp ON m.group_id = urp.group_id AND urp.user_id = #{userId} " +
            "WHERE m.group_id = #{groupId} " +
            "AND (urp.last_read_message_id IS NULL OR m.id > urp.last_read_message_id) " +
            "AND m.sender_id != #{userId}")
    int getUnreadCount(@Param("userId") Long userId, @Param("groupId") Long groupId);
}

