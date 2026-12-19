package org.asura.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.asura.ai.entity.ConversationMemory;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 对话记忆Mapper接口
 * 提供对话历史数据的持久化操作
 */
@Mapper
public interface ConversationMemoryMapper extends BaseMapper<ConversationMemory> {

    /**
     * 根据对话ID查询对话历史
     * @param conversationId 对话ID
     * @return 对话历史列表
     */
    // 原来只在接口里声明、没有 XML 也没有注解，一带 conversationId 提问就报
    // Invalid bound statement (not found)，等于有上下文的问答从来没通过
    @Select("SELECT id, conversation_id, role, content, created_at FROM conversation_memory "
            + "WHERE conversation_id = #{conversationId} ORDER BY created_at")
    List<ConversationMemory> selectByConversationId(@Param("conversationId") String conversationId);

    /**
     * 根据对话ID删除对话历史
     * @param conversationId 对话ID
     */
    @Delete("DELETE FROM conversation_memory WHERE conversation_id = #{conversationId}")
    void deleteByConversationId(@Param("conversationId") String conversationId);
}