package org.asura.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.asura.ai.entity.DocumentChunk;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 文档块Mapper接口
 * 提供文档块数据的持久化操作
 */
@Mapper
public interface DocumentChunkMapper extends BaseMapper<DocumentChunk> {

    /**
     * 根据文档ID查询所有文档块
     * @param documentId 文档ID
     * @return 文档块列表
     */
    // 这两个方法原来只在接口里声明、既没有 XML 也没有注解，一调用就报
    // Invalid bound statement (not found)。之所以一直没暴露，是因为没有任何路径真正调用它们。
    @Select("SELECT id, document_id, chunk_index, content, metadata, created_at "
            + "FROM document_chunks WHERE document_id = #{documentId} ORDER BY chunk_index")
    List<DocumentChunk> selectByDocumentId(@Param("documentId") String documentId);

    /**
     * 根据文档ID删除所有文档块
     * @param documentId 文档ID
     */
    @Delete("DELETE FROM document_chunks WHERE document_id = #{documentId}")
    void deleteByDocumentId(@Param("documentId") String documentId);
}