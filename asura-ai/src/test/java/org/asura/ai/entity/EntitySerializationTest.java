package org.asura.ai.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实体的序列化契约。
 *
 * <p>两个字段的可见性是安全属性，不是风格问题：
 * <ul>
 *   <li>{@code Document.content} 是整篇原文（可能几百 KB），标了 {@code @JsonIgnore}——
 *       文档列表接口一次返回十几条就会把响应撑爆，而且原文只该走 {@code /content} 单独取；</li>
 *   <li>{@code User.password} 是 BCrypt 哈希，{@code WRITE_ONLY} 保证"能注册进来、绝不吐出去"。</li>
 * </ul>
 * 这两个注解删掉时不会有任何编译错误，只会在接口响应里悄悄多出一个字段。</p>
 */
class EntitySerializationTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    @DisplayName("Document：content 不参与序列化，其它字段照常")
    void documentHidesContent() {
        Document doc = new Document();
        doc.setId("d-1");
        doc.setTitle("标题");
        doc.setAuthor("作者");
        doc.setFilename("f.pdf");
        doc.setOriginalFilename("原.pdf");
        doc.setFileType("application/pdf");
        doc.setFileSize(1024L);
        doc.setContent("整篇原文，不该出现在列表响应里");
        doc.setCategoryId("c-1");
        doc.setCreatedAt(LocalDateTime.of(2026, 1, 1, 10, 0));

        String body = json.writeValueAsString(doc);

        assertThat(body).doesNotContain("整篇原文");
        assertThat(body).contains("标题", "作者", "c-1");
        // setter/getter 往返，保证字段没被读成 null
        assertThat(doc.getTitle()).isEqualTo("标题");
        assertThat(doc.getAuthor()).isEqualTo("作者");
    }

    @Test
    @DisplayName("User：password 只能写进来，不能读出去")
    void userPasswordIsWriteOnly() {
        User user = new User();
        user.setId("u-1");
        user.setUsername("alice");
        user.setPassword("$2a$10$hash");
        user.setEmail("alice@example.com");
        user.setRole(Role.USER);

        String body = json.writeValueAsString(user);
        assertThat(body).doesNotContain("$2a$10$hash");
        assertThat(body).contains("alice", "USER");

        User parsed = json.readValue("""
                {"username":"bob","password":"raw-password","email":"bob@example.com"}""", User.class);
        assertThat(parsed.getPassword()).isEqualTo("raw-password");
    }

    @Test
    @DisplayName("DocumentChunk：metadata 是 JSON 字符串，原样存取")
    void chunkKeepsMetadata() {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setId("k-1");
        chunk.setDocumentId("d-1");
        chunk.setChunkIndex(0);
        chunk.setContent("片段");
        chunk.setMetadata("{\"filename\":\"f.txt\"}");

        assertThat(chunk.getMetadata()).isEqualTo("{\"filename\":\"f.txt\"}");
        assertThat(json.writeValueAsString(chunk)).contains("metadata");
    }

    @Test
    @DisplayName("ConversationMemory：主键读得回来，空串会让历史记录共用同一个 id")
    void conversationMemoryKeepsId() {
        ConversationMemory memory = new ConversationMemory();
        memory.setId("m-1");
        memory.setConversationId("c-1");
        memory.setRole("user");
        memory.setContent("问题");

        assertThat(memory.getId()).isEqualTo("m-1");
        assertThat(json.writeValueAsString(memory)).contains("\"id\":\"m-1\"");
    }
}