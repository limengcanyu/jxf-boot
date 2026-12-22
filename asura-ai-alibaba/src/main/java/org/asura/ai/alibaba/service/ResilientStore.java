package org.asura.ai.alibaba.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.lang.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 带 Redis 降级的键值存储。
 *
 * <p>对话记忆和向量文档都走这里：Redis 能用就写 Redis，用不了就落到进程内 Map，
 * 并<b>永久</b>切到内存模式，不会每个请求都再去碰一次超时。设计动机是原来的实现
 * 里 {@code storageType} 字段写着 REDIS，数据却一直存在 {@code ConcurrentHashMap} 里。
 *
 * <p>只覆盖本模块用到的五种结构：string、list（左推、截断、区间读）、set。
 * 容量和并发都很小，够用即可，不做通用 KV 抽象。
 */
@Slf4j
public class ResilientStore {

    /** 存储介质。 */
    public enum Type {
        REDIS("REDIS"),
        MEMORY("MEMORY");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final StringRedisTemplate redisTemplate;
    private volatile Type type;

    private final Map<String, String> localValues = new ConcurrentHashMap<>();
    private final Map<String, Deque<String>> localLists = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> localSets = new ConcurrentHashMap<>();

    public ResilientStore(@Nullable StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.type = Type.MEMORY;
        if (redisTemplate != null && ping()) {
            this.type = Type.REDIS;
            log.info("存储介质: REDIS（对话记忆与向量文档持久化）");
        } else {
            log.warn("存储介质: MEMORY（Redis 不可用，数据随进程消失）");
        }
    }

    public Type type() {
        return type;
    }

    private boolean ping() {
        try (var connection = redisTemplate.getConnectionFactory().getConnection()) {
            connection.ping();
            return true;
        } catch (Exception e) {
            log.debug("Redis ping 失败: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Redis 操作失败时切到内存，本次请求继续在内存里完成。
     *
     * <p>这里的调用点只有各方法里的 {@code catch}，而 {@code catch} 只有在
     * {@code type == REDIS} 时才可能进入，所以不需要再判断一次类型——那条分支永远走不到。
     */
    private void fallback(Exception cause) {
        type = Type.MEMORY;
        log.warn("Redis 操作失败，切换到 MEMORY 存储: {}", cause.getMessage());
    }

    public void set(String key, String value) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.opsForValue().set(key, value);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        localValues.put(key, value);
    }

    @Nullable
    public String get(String key) {
        if (type == Type.REDIS) {
            try {
                return redisTemplate.opsForValue().get(key);
            } catch (Exception e) {
                fallback(e);
            }
        }
        return localValues.get(key);
    }

    public void delete(String key) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.delete(key);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        localValues.remove(key);
        localLists.remove(key);
        localSets.remove(key);
    }

    /** 左推入列表（最新的在前）。 */
    public void pushList(String key, String value) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.opsForList().leftPush(key, value);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        // ArrayDeque 不是线程安全的：并发 addFirst 会丢元素、甚至把内部数组写坏。
        // 读（rangeList）与截断（trimList）都加了锁，写入必须同一把锁。
        Deque<String> deque = localLists.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addFirst(value);
        }
    }

    /** 只保留列表前 {@code max} 个元素。 */
    public void trimList(String key, int max) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.opsForList().trim(key, 0, max - 1L);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        Deque<String> deque = localLists.get(key);
        if (deque == null) {
            return;
        }
        synchronized (deque) {
            while (deque.size() > max) {
                deque.removeLast();
            }
        }
    }

    /** 读列表区间（含端点，0 是最新一条）。 */
    public List<String> rangeList(String key, int start, int end) {
        if (type == Type.REDIS) {
            try {
                List<String> values = redisTemplate.opsForList().range(key, start, end);
                return values == null ? List.of() : values;
            } catch (Exception e) {
                fallback(e);
            }
        }
        Deque<String> deque = localLists.get(key);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            List<String> all = new ArrayList<>(deque);
            if (start >= all.size()) {
                return List.of();
            }
            int to = Math.min(end + 1, all.size());
            return new ArrayList<>(all.subList(start, to));
        }
    }

    public void addToSet(String key, String member) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.opsForSet().add(key, member);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        localSets.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet()).add(member);
    }

    public void removeFromSet(String key, String member) {
        if (type == Type.REDIS) {
            try {
                redisTemplate.opsForSet().remove(key, member);
                return;
            } catch (Exception e) {
                fallback(e);
            }
        }
        Set<String> set = localSets.get(key);
        if (set != null) {
            set.remove(member);
        }
    }

    public Set<String> members(String key) {
        if (type == Type.REDIS) {
            try {
                Set<String> values = redisTemplate.opsForSet().members(key);
                return values == null ? Set.of() : values;
            } catch (Exception e) {
                fallback(e);
            }
        }
        Set<String> set = localSets.get(key);
        return set == null ? Set.of() : new LinkedHashSet<>(set);
    }
}