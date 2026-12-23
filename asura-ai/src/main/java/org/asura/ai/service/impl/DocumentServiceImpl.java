package org.asura.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.dto.AdvancedSearchRequest;
import org.asura.ai.entity.Document;
import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.asura.ai.mapper.DocumentMapper;
import org.asura.ai.service.DocumentProcessingService;
import org.asura.ai.service.DocumentService;
import org.asura.ai.utils.LikePatterns;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.ai.vectorstore.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 文档服务实现类
 * 提供文档的CRUD操作
 */
@Service
public class DocumentServiceImpl implements DocumentService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentServiceImpl.class);

    @Resource
    private DocumentMapper documentMapper;

    @Resource
    private SqlSessionTemplate sqlSessionTemplate;

    @Resource
    private DocumentProcessingService documentProcessingService;

    @Resource
    private DocumentChunkMapper documentChunkMapper;

    @Resource
    private VectorStore vectorStore;

    /**
     * 上传文档
     * 创建文档记录并处理文件内容存储到向量数据库
     * @param file 上传的文件
     * @return 文档实体
     */
    @Override
    @Transactional
    public Document uploadDocument(MultipartFile file) {
        return uploadDocument(file, null);
    }

    /**
     * 上传文档（带分类）
     * 创建文档记录并处理文件内容存储到向量数据库
     * @param file 上传的文件
     * @param categoryId 分类ID
     * @return 文档实体
     */
    @Override
    @Transactional
    public Document uploadDocument(MultipartFile file, String categoryId) {
        Document document = new Document();
        document.setId(UUID.randomUUID().toString());
        document.setFilename(UUID.randomUUID().toString() + "-" + file.getOriginalFilename());
        document.setOriginalFilename(file.getOriginalFilename());
        document.setFileType(file.getContentType());
        document.setFileSize(file.getSize());
        document.setCategoryId(categoryId);
        document.setCreatedAt(LocalDateTime.now());
        document.setUpdatedAt(LocalDateTime.now());

        documentMapper.insert(document);
        // 传主键下去：切出来的块要能指回这份文档，否则检索命中后无法回溯来源
        int chunks = documentProcessingService.processAndStore(file, document.getId());

        logger.info("上传文档成功: {}，切出 {} 块", document.getOriginalFilename(), chunks);
        return document;
    }

    /**
     * 批量上传文档
     * @param files 上传的文件列表
     * @param categoryId 分类ID
     * @return 文档列表
     */
    @Override
    @Transactional
    public List<Document> batchUploadDocuments(List<MultipartFile> files, String categoryId) {
        List<Document> documents = new ArrayList<>();
        for (MultipartFile file : files) {
            documents.add(uploadDocument(file, categoryId));
        }
        logger.info("批量上传完成，共 {} 个文件", files.size());
        return documents;
    }

    /**
     * 根据ID获取文档
     * @param id 文档ID
     * @return 文档实体，如果不存在返回null
     */
    @Override
    public Document getDocumentById(String id) {
        return documentMapper.selectById(id);
    }

    /**
     * 分页获取文档列表
     * @param page 页码
     * @param size 每页数量
     * @param categoryId 分类ID（可选）
     * @return 分页文档列表
     */
    @Override
    public PageResponse<Document> getDocuments(int page, int size, String categoryId) {
        // 原来是"把整表 selectList 出来、在内存里 subList"：documents.content 是 LONGTEXT，
        // 取一页 10 条也要把全表正文读进堆；而且 page 为负时 fromIndex 是负数，
        // 直接 allDocuments.get(-10) → IndexOutOfBoundsException → 500。
        PageResponse.requireValidPage(page, size);

        Map<String, Object> params = new HashMap<>();
        params.put("offset", PageResponse.offsetOf(page, size));
        params.put("size", size);
        String effectiveCategory = StringUtils.hasText(categoryId) ? categoryId : null;
        if (effectiveCategory != null) {
            params.put("categoryId", effectiveCategory);
        }

        List<Document> content = documentMapper.selectByPage(params);
        long totalElements = documentMapper.countByCategory(effectiveCategory);
        return new PageResponse<>(content, totalElements, page, size);
    }

    /**
     * 获取所有文档
     * @return 文档列表
     */
    @Override
    public List<Document> getAllDocuments() {
        return documentMapper.selectList(null);
    }

    /**
     * 更新文档
     * @param id 文档ID
     * @param document 更新的文档信息
     * @return 更新后的文档
     */
    @Override
    @Transactional
    public Document updateDocument(String id, Document document) {
        Document existing = documentMapper.selectById(id);
        if (existing != null) {
            // 只改传了值的字段：原来无条件 set，PUT {"title":"x"} 会把 originalFilename/fileType
            // 一起写成 null，前端看不到报错，列表里那两列就空了。title/author 原来干脆没被接收——
            // 传了也返回 200，改的是旧值，属于"静默不生效"。
            if (document.getOriginalFilename() != null) {
                existing.setOriginalFilename(document.getOriginalFilename());
            }
            if (document.getFileType() != null) {
                existing.setFileType(document.getFileType());
            }
            if (document.getTitle() != null) {
                existing.setTitle(document.getTitle());
            }
            if (document.getAuthor() != null) {
                existing.setAuthor(document.getAuthor());
            }
            if (document.getCategoryId() != null) {
                existing.setCategoryId(document.getCategoryId());
            }
            existing.setUpdatedAt(LocalDateTime.now());
            documentMapper.updateById(existing);
            logger.info("更新文档: {}", id);
        }
        return existing;
    }

    /**
     * 读取文档全文：优先按块序号拼接（与检索用的是同一份内容），没有块时退回 documents.content
     */
    @Override
    public String getDocumentContent(String id) {
        List<DocumentChunk> chunks = documentChunkMapper.selectByDocumentId(id);
        if (!chunks.isEmpty()) {
            return chunks.stream()
                    .sorted(Comparator.comparing(DocumentChunk::getChunkIndex))
                    .map(DocumentChunk::getContent)
                    .collect(Collectors.joining("\n\n"));
        }
        Document document = documentMapper.selectById(id);
        return document == null ? null : document.getContent();
    }

    /**
     * 删除文档
     * @param id 文档ID
     */
    @Override
    @Transactional
    public void deleteDocument(String id) {
        // 原来只删 documents 一行，块和向量都留在原地：删完还能被 RAG 检索到，属于脏数据
        List<DocumentChunk> chunks = documentChunkMapper.selectByDocumentId(id);
        if (!chunks.isEmpty()) {
            vectorStore.delete(chunks.stream().map(DocumentChunk::getId).toList());
            documentChunkMapper.deleteByDocumentId(id);
        }
        documentMapper.deleteById(id);
        logger.info("删除文档: {}，同时清理 {} 个块", id, chunks.size());
    }

    /**
     * 根据关键词搜索文档
     * @param keyword 关键词
     * @return 匹配的文档列表
     */
    @Override
    public List<Document> searchDocuments(String keyword) {
        return sqlSessionTemplate.selectList("org.asura.ai.mapper.DocumentMapper.searchByKeyword",
                LikePatterns.escape(keyword));
    }

    /**
     * 根据关键词搜索文档（分页）
     * @param keyword 关键词
     * @param page 页码
     * @param size 每页数量
     * @return 分页匹配的文档列表
     */
    @Override
    public PageResponse<Document> searchDocuments(String keyword, int page, int size) {
        // 空关键词在 SQL 里是 LIKE CONCAT('%', NULL, '%') —— 条件恒为 NULL，
        // 不报错、只是什么都搜不到，前端会以为"库里没有"。这里直接拒掉。
        if (!StringUtils.hasText(keyword)) {
            throw new IllegalArgumentException("搜索关键词不能为空");
        }
        PageResponse.requireValidPage(page, size);

        // 转义后再拼 LIKE：否则搜一个 % 就是全表、搜 _ 匹配任意单字符（都不报错，只返回错结果）
        String pattern = LikePatterns.escape(keyword);

        Map<String, Object> params = new HashMap<>();
        params.put("keyword", pattern);
        params.put("offset", PageResponse.offsetOf(page, size));
        params.put("size", size);

        List<Document> content = sqlSessionTemplate.selectList("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage", params);
        Long totalElements = sqlSessionTemplate.selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", pattern);

        return new PageResponse<>(content, totalElements == null ? 0L : totalElements, page, size);
    }

    @Override
    public List<Document> advancedSearch(AdvancedSearchRequest request) {
        LambdaQueryWrapper<Document> query = new LambdaQueryWrapper<>();

        if (StringUtils.hasText(request.getKeyword())) {
            String pattern = LikePatterns.escape(request.getKeyword());
            // 正文有两个来源：老数据（种子/迁移）在 documents.content，
            // 新的上传路径只写 document_chunks（documents.content 为 NULL）。
            // 两个都要查，否则修好一边就漏另一边。
            query.and(q -> q.like(Document::getTitle, pattern)
                    .or().like(Document::getOriginalFilename, pattern)
                    .or().like(Document::getContent, pattern)
                    .or().exists("SELECT 1 FROM document_chunks c "
                            + "WHERE c.document_id = documents.id "
                            + "AND c.content LIKE {0}", "%" + pattern + "%"));
        }

        if (request.getCategoryId() != null) {
            query.eq(Document::getCategoryId, request.getCategoryId());
        }

        if (StringUtils.hasText(request.getAuthor())) {
            query.like(Document::getAuthor, LikePatterns.escape(request.getAuthor()));
        }

        if (request.getStartDate() != null) {
            query.ge(Document::getCreatedAt, request.getStartDate());
        }

        if (request.getEndDate() != null) {
            query.le(Document::getCreatedAt, request.getEndDate());
        }

        // created_at 秒精度，同秒多条时只按它排序先后不定；补 id 让顺序确定
        query.orderByDesc(Document::getCreatedAt).orderByDesc(Document::getId);

        return documentMapper.selectList(query);
    }
}