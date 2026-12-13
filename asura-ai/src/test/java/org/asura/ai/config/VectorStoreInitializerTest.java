package org.asura.ai.config;

import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动时把库里的块灌进向量库，不启 Spring。
 *
 * <p>关键是 id 对齐：这里必须用 chunk 表主键当向量 id，与上传时写的那一份一致，
 * 否则重启后同一段内容在向量库里出现两套 id，检索命中的旧 id 回查不到任何行。
 */
class VectorStoreInitializerTest {

    private final DocumentChunkMapper chunkMapper = mock(DocumentChunkMapper.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final VectorStoreInitializer initializer = new VectorStoreInitializer();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(initializer, "documentChunkMapper", chunkMapper);
        ReflectionTestUtils.setField(initializer, "vectorStore", vectorStore);
    }

    private static DocumentChunk chunk(String id, String docId, int index, String content) {
        DocumentChunk c = new DocumentChunk();
        c.setId(id);
        c.setDocumentId(docId);
        c.setChunkIndex(index);
        c.setContent(content);
        return c;
    }

    @Test
    @DisplayName("库里没有块时直接返回，不碰向量库")
    void emptyTableDoesNothing() throws Exception {
        when(chunkMapper.selectList(any())).thenReturn(List.of());

        initializer.run(null);

        verify(vectorStore, never()).add(anyList());
    }

    @Test
    @DisplayName("有块时按主键原样搬：id、正文、来源元数据都要对上")
    @SuppressWarnings("unchecked")
    void loadsEveryChunkWithSameIds() throws Exception {
        when(chunkMapper.selectList(any())).thenReturn(List.of(
                chunk("c1", "doc-1", 0, "第一段"),
                chunk("c2", "doc-1", 1, "第二段")));

        initializer.run(null);

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(captor.capture());
        List<Document> docs = captor.getValue();
        assertThat(docs).extracting(Document::getId).containsExactly("c1", "c2");
        assertThat(docs).extracting(Document::getText).containsExactly("第一段", "第二段");
        assertThat(docs.get(1).getMetadata())
                .containsEntry("documentId", "doc-1")
                .containsEntry("chunkIndex", 1);
    }
}