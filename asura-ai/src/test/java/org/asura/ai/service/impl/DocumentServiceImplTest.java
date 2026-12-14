package org.asura.ai.service.impl;

import org.asura.ai.dto.AdvancedSearchRequest;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.entity.Document;
import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.asura.ai.mapper.DocumentMapper;
import org.asura.ai.service.DocumentProcessingService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文档 CRUD，不启 Spring。
 *
 * <p>重点钉两件事：上传时必须把文档主键传给切片服务（否则切出来的块回指不到源文档），
 * 删除时必须连块和向量一起清（早先只删 documents 一行，删完的文档还能被 RAG 检索到）。
 */
class DocumentServiceImplTest {

    private final DocumentMapper documentMapper = mock(DocumentMapper.class);
    private final DocumentChunkMapper chunkMapper = mock(DocumentChunkMapper.class);
    private final DocumentProcessingService processingService = mock(DocumentProcessingService.class);
    private final SqlSessionTemplate sqlSessionTemplate = mock(SqlSessionTemplate.class);
    private final VectorStore vectorStore = mock(VectorStore.class);

    private final DocumentServiceImpl service = new DocumentServiceImpl();

    /**
     * LambdaQueryWrapper 要靠 MyBatis-Plus 的列名缓存把 {@code Document::getTitle} 翻成列名，
     * 纯单测里没人建这份缓存，不预热会抛 "can not find lambda cache for this entity"。
     */
    @BeforeAll
    static void primeTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), Document.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "documentMapper", documentMapper);
        ReflectionTestUtils.setField(service, "documentChunkMapper", chunkMapper);
        ReflectionTestUtils.setField(service, "documentProcessingService", processingService);
        ReflectionTestUtils.setField(service, "sqlSessionTemplate", sqlSessionTemplate);
        ReflectionTestUtils.setField(service, "vectorStore", vectorStore);
    }

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "text/plain", "hello".getBytes());
    }

    private static Document document(String id, String categoryId) {
        Document d = new Document();
        d.setId(id);
        d.setOriginalFilename(id + ".txt");
        d.setCategoryId(categoryId);
        return d;
    }

    @Test
    @DisplayName("上传时补齐元信息，并把文档主键交给切片服务")
    void uploadFillsMetadataAndPassesDocumentId() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(3);

        Document saved = service.uploadDocument(file("note.txt"), "cat-7");

        assertThat(saved.getId()).isNotBlank();
        assertThat(saved.getOriginalFilename()).isEqualTo("note.txt");
        assertThat(saved.getFileType()).isEqualTo("text/plain");
        assertThat(saved.getFileSize()).isEqualTo(5L);
        assertThat(saved.getCategoryId()).isEqualTo("cat-7");
        // 存储名是「另一个 UUID + 原文件名」，与主键不是同一个 UUID，这里只钉形状
        assertThat(saved.getFilename())
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}-note\\.txt");
        assertThat(saved.getCreatedAt()).isNotNull();

        verify(documentMapper).insert(saved);
        // 关键：传的是刚生成的主键，不是 null
        verify(processingService).processAndStore(any(MultipartFile.class), eq(saved.getId()));
    }

    @Test
    @DisplayName("不带分类上传时 categoryId 为空")
    void uploadWithoutCategoryKeepsNullCategory() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(1);

        Document saved = service.uploadDocument(file("a.txt"));

        assertThat(saved.getCategoryId()).isNull();
        verify(processingService).processAndStore(any(MultipartFile.class), eq(saved.getId()));
    }

    @Test
    @DisplayName("批量上传逐个入库，每个文件各切一次")
    void batchUploadInsertsEachFile() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(2);

        List<Document> saved = service.batchUploadDocuments(List.of(file("a.txt"), file("b.txt")), "cat-1");

        assertThat(saved).hasSize(2);
        assertThat(saved).extracting(Document::getOriginalFilename).containsExactly("a.txt", "b.txt");
        verify(documentMapper, times(2)).insert(any(Document.class));
        verify(processingService, times(2)).processAndStore(any(MultipartFile.class), anyString());
    }

    @Test
    @DisplayName("单项查询直接透传 mapper")
    void getDocumentByIdDelegates() {
        Document d = document("d1", null);
        when(documentMapper.selectById("d1")).thenReturn(d);

        assertThat(service.getDocumentById("d1")).isSameAs(d);
    }

    @Test
    @DisplayName("分页：总数取全量，页内按 page×size 切片")
    void getDocumentsSlicesByPage() {
        List<Document> all = List.of(document("d1", null), document("d2", null), document("d3", null));
        when(documentMapper.selectList(any())).thenReturn(all);

        PageResponse<Document> first = service.getDocuments(0, 2, null);
        assertThat(first.getContent()).extracting(Document::getId).containsExactly("d1", "d2");
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);

        PageResponse<Document> second = service.getDocuments(1, 2, null);
        assertThat(second.getContent()).extracting(Document::getId).containsExactly("d3");
    }

    @Test
    @DisplayName("分页越界返回空页而不是抛 IndexOutOfBounds")
    void getDocumentsBeyondLastPageReturnsEmpty() {
        when(documentMapper.selectList(any())).thenReturn(List.of(document("d1", null)));

        PageResponse<Document> page = service.getDocuments(5, 10, null);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("按分类筛选在内存里做，只留匹配项")
    void getDocumentsFiltersByCategory() {
        when(documentMapper.selectList(any())).thenReturn(List.of(
                document("d1", "cat-1"), document("d2", "cat-2"), document("d3", "cat-1")));

        PageResponse<Document> page = service.getDocuments(0, 10, "cat-1");

        assertThat(page.getContent()).extracting(Document::getId).containsExactly("d1", "d3");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("更新：存在才写，字段以入参为准")
    void updateDocumentWritesWhenExists() {
        Document existing = document("d1", "old");
        when(documentMapper.selectById("d1")).thenReturn(existing);

        Document patch = new Document();
        patch.setOriginalFilename("new.txt");
        patch.setFileType("text/markdown");
        patch.setCategoryId("new-cat");

        Document result = service.updateDocument("d1", patch);

        assertThat(result).isSameAs(existing);
        assertThat(existing.getOriginalFilename()).isEqualTo("new.txt");
        assertThat(existing.getFileType()).isEqualTo("text/markdown");
        assertThat(existing.getCategoryId()).isEqualTo("new-cat");
        assertThat(existing.getUpdatedAt()).isNotNull();
        verify(documentMapper).updateById(existing);
    }

    @Test
    @DisplayName("更新不存在的文档：返回 null 且不落库")
    void updateMissingDocumentIsNoop() {
        when(documentMapper.selectById("nope")).thenReturn(null);

        assertThat(service.updateDocument("nope", new Document())).isNull();
        verify(documentMapper, never()).updateById(any(Document.class));
    }

    @Test
    @DisplayName("读全文：有块时按序号拼接，与检索用同一份内容")
    void getContentJoinsChunksInOrder() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of(
                chunk("c2", 1, "第二段"), chunk("c1", 0, "第一段")));

        assertThat(service.getDocumentContent("d1")).isEqualTo("第一段\n\n第二段");
        verify(documentMapper, never()).selectById(anyString());
    }

    @Test
    @DisplayName("读全文：没有块时退回 documents.content")
    void getContentFallsBackToDocumentColumn() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());
        Document d = document("d1", null);
        d.setContent("整篇正文");
        when(documentMapper.selectById("d1")).thenReturn(d);

        assertThat(service.getDocumentContent("d1")).isEqualTo("整篇正文");
    }

    @Test
    @DisplayName("读全文：块和文档都没有时返回 null")
    void getContentReturnsNullWhenNothingFound() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());
        when(documentMapper.selectById("d1")).thenReturn(null);

        assertThat(service.getDocumentContent("d1")).isNull();
    }

    @Test
    @DisplayName("删除时连块和向量一起清，不留脏数据")
    void deleteAlsoRemovesChunksAndVectors() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of(
                chunk("c1", 0, "a"), chunk("c2", 1, "b")));

        service.deleteDocument("d1");

        verify(vectorStore).delete(anyList());
        verify(chunkMapper).deleteByDocumentId("d1");
        verify(documentMapper).deleteById("d1");
    }

    @Test
    @DisplayName("删除没有块的文档：不碰向量库")
    void deleteWithoutChunksSkipsVectorStore() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());

        service.deleteDocument("d1");

        verify(vectorStore, never()).delete(anyList());
        verify(chunkMapper, never()).deleteByDocumentId(anyString());
        verify(documentMapper).deleteById("d1");
    }

    @Test
    @DisplayName("关键词搜索直接走 mapper 里的 SQL")
    void searchDocumentsUsesNamedStatement() {
        List<Document> hits = List.of(document("d1", null));
        when(sqlSessionTemplate.<Document>selectList("org.asura.ai.mapper.DocumentMapper.searchByKeyword", "rag"))
                .thenReturn(hits);

        assertThat(service.searchDocuments("rag")).isSameAs(hits);
    }

    @Test
    @DisplayName("分页搜索：offset 按页码换算，总数单独查")
    void pagedSearchComputesOffset() {
        when(sqlSessionTemplate.<Document>selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), any()))
                .thenReturn(List.of(document("d2", null)));
        when(sqlSessionTemplate.<Long>selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", "rag"))
                .thenReturn(7L);

        PageResponse<Document> page = service.searchDocuments("rag", 2, 3);

        assertThat(page.getTotalElements()).isEqualTo(7);
        assertThat(page.getPageNumber()).isEqualTo(2);
        assertThat(page.getContent()).extracting(Document::getId).containsExactly("d2");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(sqlSessionTemplate).selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), params.capture());
        assertThat(params.getValue())
                .containsEntry("offset", 6).containsEntry("size", 3).containsEntry("keyword", "rag");
    }

    @Test
    @DisplayName("高级搜索的空条件不加任何 where，只按创建时间倒序")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void advancedSearchWithEmptyRequestOnlySorts() {
        service.advancedSearch(new AdvancedSearchRequest());

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(documentMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql).doesNotContain("WHERE").contains("ORDER BY");
    }

    @Test
    @DisplayName("高级搜索把关键词、分类、作者、时间区间都带上")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void advancedSearchBuildsAllConditions() {
        AdvancedSearchRequest req = new AdvancedSearchRequest();
        req.setKeyword("向量");
        req.setCategoryId("cat-9");
        req.setAuthor("rock");
        req.setStartDate(LocalDateTime.of(2026, 1, 1, 0, 0));
        req.setEndDate(LocalDateTime.of(2026, 12, 31, 23, 59));

        service.advancedSearch(req);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(documentMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        // 四类条件都要落到 SQL 上：关键词（标题/正文各一个 like）、分类、作者、创建时间区间
        assertThat(sql)
                .contains("title")
                .contains("content")
                .contains("category_id")
                .contains("author")
                .contains("created_at")
                .contains("ORDER BY");
        // 时间区间是两个独立条件（>= 起、<= 止），不是包在一起的一个
        assertThat(sql).contains("created_at >=").contains("created_at <=");

        // 分类按字符串绑定：早年 DTO 用 Long，绑出去是 bigint，PostgreSQL 拿它比 varchar 会直接报错
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue();
        assertThat(wrapper.getParamNameValuePairs().values())
                .contains("cat-9")
                .anyMatch(v -> v instanceof LocalDateTime);
    }

    private static DocumentChunk chunk(String id, int index, String content) {
        DocumentChunk c = new DocumentChunk();
        c.setId(id);
        c.setDocumentId("d1");
        c.setChunkIndex(index);
        c.setContent(content);
        return c;
    }

    @Test
    @DisplayName("getAllDocuments 直接全表查（不分页）")
    void getAllDocumentsQueriesTable() {
        java.util.List<org.asura.ai.entity.Document> all =
                java.util.List.of(new org.asura.ai.entity.Document());
        org.mockito.Mockito.when(documentMapper.selectList(org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(all);

        assertThat(service.getAllDocuments()).isSameAs(all);
    }
}
