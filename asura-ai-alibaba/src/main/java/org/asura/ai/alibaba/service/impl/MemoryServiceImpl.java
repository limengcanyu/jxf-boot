package org.asura.ai.alibaba.service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.entity.ConversationMemory;
import org.asura.ai.alibaba.service.MemoryService;
import org.asura.ai.alibaba.service.ResilientStore;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 对话记忆实现。
 *
 * <p>原实现声称用了 Redis，实际数据全在进程内的 {@code ConcurrentHashMap}，
 * {@code storageType} 字段只是摆设；而且 {@code computeIfAbsent} 之后对
 * {@code ArrayList} 直接 {@code add}，多线程写会互相覆盖。
 *
 * <p>现在消息以 JSON 存进 {@link ResilientStore} 的 list，Redis 可用就真落 Redis，
 * 不可用才退到内存；写入是"左推 + 截断"，读出来再反转成时间正序，
 * 不再有可变列表被并发修改的问题。
 */
@Slf4j
@Service
public class MemoryServiceImpl implements MemoryService {

    private static final String KEY_PREFIX = "asura:memory:";

    private final ResilientStore store;
    private final ObjectMapper objectMapper;
    private final int maxHistory;

    public MemoryServiceImpl(ResilientStore store, ObjectMapper objectMapper, AiProperties properties) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.maxHistory = properties.memory().maxHistory();
    }

    @Override
    public void save(String conversationId, String role, String content) {
        // 空白内容不落历史：模型偶尔会回空串（超时、被截断），存进去只会在下一轮
        // 的提示词里多出一行 "assistant: "，既没用又占配额
        if (conversationId == null || conversationId.isBlank() || content == null || content.isBlank()) {
            return;
        }
        ConversationMemory memory = new ConversationMemory(conversationId, role, content, LocalDateTime.now());
        store.pushList(key(conversationId), objectMapper.writeValueAsString(memory));
        store.trimList(key(conversationId), maxHistory);
        log.debug("已保存对话 - conversationId={}, role={}, length={}", conversationId, role, content.length());
    }

    @Override
    public List<ConversationMemory> getHistory(String conversationId, int limit) {
        if (conversationId == null || conversationId.isBlank() || limit <= 0) {
            return List.of();
        }
        List<String> raw = store.rangeList(key(conversationId), 0, limit - 1);
        if (raw.isEmpty()) {
            return List.of();
        }
        List<ConversationMemory> result = new ArrayList<>(raw.size());
        for (String json : raw) {
            try {
                result.add(objectMapper.readValue(json, ConversationMemory.class));
            } catch (Exception e) {
                log.warn("对话记录反序列化失败，已跳过: {}", e.getMessage());
            }
        }
        Collections.reverse(result);
        return result;
    }

    @Override
    public boolean delete(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return false;
        }
        boolean existed = !store.rangeList(key(conversationId), 0, 0).isEmpty();
        store.delete(key(conversationId));
        log.debug("已删除对话 - conversationId={}, existed={}", conversationId, existed);
        return existed;
    }

    @Override
    public String storageType() {
        return store.type().label();
    }

    private String key(String conversationId) {
        return KEY_PREFIX + conversationId;
    }
}
