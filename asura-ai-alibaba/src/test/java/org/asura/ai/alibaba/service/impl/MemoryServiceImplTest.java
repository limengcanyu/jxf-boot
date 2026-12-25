package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.entity.ConversationMemory;
import org.asura.ai.alibaba.service.ResilientStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class MemoryServiceImplTest {

    private ResilientStore store;
    private MemoryServiceImpl memoryService;

    @BeforeEach
    void setUp() {
        store = new ResilientStore(null);
        memoryService = new MemoryServiceImpl(
                store,
                new ObjectMapper(),
                new AiProperties("test", new AiProperties.Memory(5), new AiProperties.Vector(64)));
    }

    @Test
    @DisplayName("保存后能读出角色与内容")
    void savesAndReads() {
        memoryService.save("c1", ConversationMemory.ROLE_USER, "你好");
        List<ConversationMemory> history = memoryService.getHistory("c1", 10);

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().role()).isEqualTo("user");
        assertThat(history.getFirst().content()).isEqualTo("你好");
        assertThat(history.getFirst().createdAt()).isNotNull();
    }

    @Test
    @DisplayName("历史按时间正序返回，最早的在前面")
    void returnsChronologicalOrder() {
        memoryService.save("c1", ConversationMemory.ROLE_USER, "第一句");
        memoryService.save("c1", ConversationMemory.ROLE_ASSISTANT, "第二句");
        memoryService.save("c1", ConversationMemory.ROLE_USER, "第三句");

        assertThat(memoryService.getHistory("c1", 10))
                .extracting(ConversationMemory::content)
                .containsExactly("第一句", "第二句", "第三句");
    }

    @Test
    @DisplayName("limit 只取最近 N 条")
    void limitTakesLatest() {
        for (int i = 1; i <= 4; i++) {
            memoryService.save("c1", ConversationMemory.ROLE_USER, "第" + i + "句");
        }
        assertThat(memoryService.getHistory("c1", 2))
                .extracting(ConversationMemory::content)
                .containsExactly("第3句", "第4句");
    }

    @Test
    @DisplayName("超过 maxHistory 时丢弃最早的")
    void trimsToMaxHistory() {
        for (int i = 1; i <= 7; i++) {
            memoryService.save("c1", ConversationMemory.ROLE_USER, "第" + i + "句");
        }
        List<ConversationMemory> history = memoryService.getHistory("c1", 100);
        assertThat(history).hasSize(5);
        assertThat(history.getFirst().content()).isEqualTo("第3句");
        assertThat(history.getLast().content()).isEqualTo("第7句");
    }

    @Test
    @DisplayName("删除返回是否真的删掉了，重复删除返回 false")
    void deleteReportsExistence() {
        memoryService.save("c1", ConversationMemory.ROLE_USER, "你好");

        assertThat(memoryService.delete("c1")).isTrue();
        assertThat(memoryService.delete("c1")).isFalse();
        assertThat(memoryService.getHistory("c1", 10)).isEmpty();
    }

    @Test
    @DisplayName("不同会话互不影响，非法参数安全返回空")
    void isolatesConversations() {
        memoryService.save("c1", ConversationMemory.ROLE_USER, "A");
        memoryService.save("c2", ConversationMemory.ROLE_USER, "B");

        assertThat(memoryService.getHistory("c1", 10)).extracting(ConversationMemory::content).containsExactly("A");
        assertThat(memoryService.getHistory("c2", 10)).extracting(ConversationMemory::content).containsExactly("B");
        assertThat(memoryService.getHistory("c1", 0)).isEmpty();
        assertThat(memoryService.getHistory(null, 10)).isEmpty();
    }

    @Test
    @DisplayName("没有 Redis 时存储类型是 MEMORY")
    void reportsStorageType() {
        assertThat(memoryService.storageType()).isEqualTo("MEMORY");
    }

    @Test
    @DisplayName("会话 ID 为空或内容是 null 时静默跳过，不写脏记录")
    void skipsInvalidWrites() {
        memoryService.save(null, ConversationMemory.ROLE_USER, "内容");
        memoryService.save("  ", ConversationMemory.ROLE_USER, "内容");
        memoryService.save("c1", ConversationMemory.ROLE_USER, null);
        memoryService.save("c1", ConversationMemory.ROLE_USER, "   ");

        assertThat(memoryService.getHistory("c1", 10)).isEmpty();
        assertThat(memoryService.delete(null)).isFalse();
        assertThat(memoryService.delete("  ")).isFalse();
    }

    @Test
    @DisplayName("存储里混进坏 JSON 时跳过该条，其余记录照常返回")
    void skipsCorruptedRecords() {
        memoryService.save("c1", ConversationMemory.ROLE_USER, "正常的一条");
        // 直接往底层存储塞一条不是 JSON 的记录，模拟历史数据/手工改库
        store.pushList("asura:memory:c1", "{not-json");

        List<ConversationMemory> history = memoryService.getHistory("c1", 10);

        assertThat(history).extracting(ConversationMemory::content).containsExactly("正常的一条");
    }

    @Test
    @DisplayName("会话 ID 只有空白字符时也直接返回空，不去拼 asura:memory:   这种脏 key")
    void blankConversationIdReturnsEmpty() {
        memoryService.save("   ", ConversationMemory.ROLE_USER, "不该落库");
        assertThat(memoryService.getHistory("   ", 10)).isEmpty();
    }

    @Test
    @DisplayName("limit 为 0 直接返回空，一次都不去查存储")
    void nonPositiveLimitSkipsStoreEntirely() {
        // 空结果靠"查了但是没查到"也能凑出来，所以要用 mock 盯住调用本身：
        // limit <= 0 时不该产生任何一次 rangeList（真 Redis 上那就是一次网络往返）
        ResilientStore mocked = mock(ResilientStore.class);
        MemoryServiceImpl service = new MemoryServiceImpl(
                mocked,
                new ObjectMapper(),
                new AiProperties("test", new AiProperties.Memory(5), new AiProperties.Vector(64)));

        assertThat(service.getHistory("c1", 0)).isEmpty();
        verify(mocked, never()).rangeList(anyString(), anyInt(), anyInt());
    }
}
