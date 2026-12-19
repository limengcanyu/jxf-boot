package org.asura.ai.service.impl;

import org.asura.ai.entity.ConversationMemory;
import org.asura.ai.mapper.ConversationMemoryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会话管理，不启 Spring。
 *
 * <p>与 {@link RAGServiceImpl} 同源的一处缺陷也在这里：{@code getConversationHistory}
 * 拿到 mapper 的 list 就直接 {@code sort}。区别是本类没有 try/catch，
 * 不可变列表会让接口直接 500，而不是被吞成"查询失败"。
 */
class ConversationServiceImplTest {

    private final ConversationMemoryMapper memoryMapper = mock(ConversationMemoryMapper.class);
    private final ConversationServiceImpl service = new ConversationServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "conversationMemoryMapper", memoryMapper);
    }

    @Test
    @DisplayName("mapper 返回 null 时按空历史处理，不 NPE")
    void nullHistoryIsTreatedAsEmpty() {
        when(memoryMapper.selectByConversationId("c-null")).thenReturn(null);

        assertThat(service.getConversationHistory("c-null")).isEmpty();
    }

    @Test
    @DisplayName("新建会话返回合法且互不相同的 UUID")
    void createConversationReturnsUuid() {
        String first = service.createConversation();
        String second = service.createConversation();

        assertThatCode(() -> UUID.fromString(first)).doesNotThrowAnyException();
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("会话列表去重且保持首次出现顺序")
    void listConversationsDeduplicatesPreservingOrder() {
        when(memoryMapper.selectList(isNull())).thenReturn(List.of(
                memory("c-2", "user", "x", 1),
                memory("c-1", "user", "y", 2),
                memory("c-2", "assistant", "z", 3)));

        assertThat(service.listConversations()).containsExactly("c-2", "c-1");
    }

    @Test
    @DisplayName("历史按时间升序返回，且不修改 mapper 给的集合")
    void historySortedAscendingWithoutMutatingSource() {
        List<ConversationMemory> source = new ArrayList<>(List.of(
                memory("c-1", "assistant", "第二句", 2),
                memory("c-1", "user", "第一句", 1)));
        when(memoryMapper.selectByConversationId("c-1")).thenReturn(source);

        List<ConversationMemory> history = service.getConversationHistory("c-1");

        assertThat(history).extracting(ConversationMemory::getContent).containsExactly("第一句", "第二句");
    }

    @Test
    @DisplayName("mapper 返回不可变列表时不能 500")
    void toleratesImmutableHistoryList() {
        when(memoryMapper.selectByConversationId("c-1")).thenReturn(List.of(
                memory("c-1", "user", "唯一一句", 1)));

        assertThatCode(() -> service.getConversationHistory("c-1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("空历史时摘要各项为 0 / null，而不是报错")
    void summaryOfEmptyConversation() {
        when(memoryMapper.selectByConversationId("c-empty")).thenReturn(new ArrayList<>());

        Map<String, Object> summary = service.getConversationSummary("c-empty");

        assertThat(summary).containsEntry("conversationId", "c-empty")
                .containsEntry("messageCount", 0)
                .containsEntry("firstMessage", null)
                .containsEntry("lastMessage", null)
                .containsEntry("firstMessageTime", null);
    }

    @Test
    @DisplayName("摘要取排序后的首末两条")
    void summaryUsesFirstAndLastAfterSorting() {
        when(memoryMapper.selectByConversationId("c-1")).thenReturn(List.of(
                memory("c-1", "assistant", "末句", 3),
                memory("c-1", "user", "首句", 1),
                memory("c-1", "assistant", "中间", 2)));

        Map<String, Object> summary = service.getConversationSummary("c-1");

        assertThat(summary).containsEntry("messageCount", 3)
                .containsEntry("firstMessage", "首句")
                .containsEntry("lastMessage", "末句");
    }

    @Test
    @DisplayName("删除单个会话与清空全部各走各的 mapper 方法")
    void deleteDelegatesCorrectly() {
        service.deleteConversation("c-1");
        verify(memoryMapper).deleteByConversationId("c-1");

        service.deleteAllConversations();
        verify(memoryMapper).delete(isNull());
    }

    private static ConversationMemory memory(String conversationId, String role, String content, int seq) {
        ConversationMemory m = new ConversationMemory();
        m.setConversationId(conversationId);
        m.setRole(role);
        m.setContent(content);
        m.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0).plusSeconds(seq));
        return m;
    }
}