package org.asura.ai.alibaba.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * Redis 降级存储。
 *
 * <p>这个类是整个模块"能不能在没 Redis 的机器上跑"的关键，也是覆盖难点：
 * 每条方法都有 {@code REDIS 成功 / REDIS 抛异常 → 降级 / 内存} 三条路径。
 * 这里用 mock 的 {@code StringRedisTemplate} 把三条都走一遍——不连真 Redis，
 * 但"抛了异常之后数据还能落回内存"这件事必须验，否则降级就是一句空话。</p>
 */
class ResilientStoreTest {

    private StringRedisTemplate template;
    private ValueOperations<String, String> valueOps;
    private ListOperations<String, String> listOps;
    private SetOperations<String, String> setOps;

    /**
     * 造一个 ping 得通的 Redis 模板。
     *
     * <p>注意 ops 的三个 mock 必须存成字段：{@code doThrow(...).when(template.opsForList()).leftPush(...)}
     * 会把 {@code template.opsForList()} 本身当成待完成的 stubbing，直接抛 {@code UnfinishedStubbingException}。</p>
     */
    @SuppressWarnings("unchecked")
    private StringRedisTemplate redisUp() {
        template = mock(StringRedisTemplate.class);
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        when(template.getConnectionFactory()).thenReturn(factory);
        when(factory.getConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn("PONG");
        valueOps = mock(ValueOperations.class);
        listOps = mock(ListOperations.class);
        setOps = mock(SetOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        when(template.opsForList()).thenReturn(listOps);
        when(template.opsForSet()).thenReturn(setOps);
        return template;
    }

    @Test
    @DisplayName("没有 RedisTemplate 时是内存模式，读写删都在进程内生效")
    void memoryModeWithoutTemplate() {
        ResilientStore store = new ResilientStore(null);

        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        assertThat(store.type().label()).isEqualTo("MEMORY");

        store.set("k", "v");
        assertThat(store.get("k")).isEqualTo("v");

        store.delete("k");
        assertThat(store.get("k")).isNull();
    }

    @Test
    @DisplayName("ping 得通就用 Redis，读写删都打到 Redis 上")
    void usesRedisWhenPingSucceeds() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);

        assertThat(store.type()).isEqualTo(ResilientStore.Type.REDIS);

        store.set("k", "v");
        verify(valueOps).set("k", "v");

        when(valueOps.get("k")).thenReturn("from-redis");
        assertThat(store.get("k")).isEqualTo("from-redis");

        store.delete("k");
        verify(template).delete("k");
    }

    @Test
    @DisplayName("ping 抛异常时退回内存，不会让构造失败")
    void pingFailureFallsBackToMemory() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        when(template.getConnectionFactory()).thenReturn(factory);
        when(factory.getConnection()).thenThrow(new RuntimeException("connection refused"));

        assertThat(new ResilientStore(template).type()).isEqualTo(ResilientStore.Type.MEMORY);
    }

    @Test
    @DisplayName("连 connectionFactory 都没有（只配了半套）也退回内存")
    void missingConnectionFactoryFallsBackToMemory() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        when(template.getConnectionFactory()).thenReturn(null);

        assertThat(new ResilientStore(template).type()).isEqualTo(ResilientStore.Type.MEMORY);
    }

    @Test
    @DisplayName("Redis 写失败 → 永久降级，本次写落内存且后续读得到")
    void setFailureFallsBackAndKeepsValue() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("write timeout")).when(valueOps).set("k", "v");

        store.set("k", "v");

        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        assertThat(store.get("k")).isEqualTo("v");
    }

    @Test
    @DisplayName("Redis 读失败 → 降级并从内存返回")
    void getFailureFallsBackToMemory() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        when(valueOps.get("k")).thenThrow(new RuntimeException("read timeout"));

        assertThat(store.get("k")).isNull();
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
    }

    @Test
    @DisplayName("Redis 删除失败 → 降级，并在内存里删掉同 key")
    void deleteFailureFallsBackToMemory() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("delete timeout")).when(template).delete("k");

        store.delete("k");

        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        assertThat(store.get("k")).isNull();
    }

    @Test
    @DisplayName("pushList 在 Redis 上左推；读区间返回 null 时给空列表")
    void pushListOnRedisAndNullRange() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);

        store.pushList("list", "a");
        verify(listOps).leftPush("list", "a");

        when(listOps.range("list", 0, 9)).thenReturn(null);
        assertThat(store.rangeList("list", 0, 9)).isEmpty();
    }

    @Test
    @DisplayName("list 写失败 → 降级，push/trim/range 全在内存里继续工作")
    void listOperationsFallBackToMemory() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("list down")).when(listOps).leftPush("list", "a");

        store.pushList("list", "a");
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);

        store.pushList("list", "b");
        store.pushList("list", "c");
        // 内存里 latest 在最前，与 Redis 的 LLEFT 语义一致
        assertThat(store.rangeList("list", 0, 1)).containsExactly("c", "b");

        store.trimList("list", 2);
        assertThat(store.rangeList("list", 0, 9)).containsExactly("c", "b");

        // 区间越界返回空，而不是抛
        assertThat(store.rangeList("list", 5, 9)).isEmpty();
        assertThat(store.rangeList("missing", 0, 9)).isEmpty();
    }

    @Test
    @DisplayName("trim 失败也会降级，并且对不存在的列表保持沉默")
    void trimFailureFallsBack() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("trim down")).when(listOps).trim("list", 0, 4L);

        store.trimList("list", 5);

        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        store.trimList("never-existed", 3);
    }

    @Test
    @DisplayName("range 在 Redis 上抛异常 → 降级并返回内存里的值")
    void rangeFailureFallsBack() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        when(listOps.range("list", 0, 9)).thenThrow(new RuntimeException("range down"));

        assertThat(store.rangeList("list", 0, 9)).isEmpty();
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
    }

    @Test
    @DisplayName("set 结构：Redis 上 add/remove/members，members 返回 null 时给空集合")
    void setOperationsOnRedis() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);

        store.addToSet("s", "a");
        verify(setOps).add("s", "a");

        store.removeFromSet("s", "a");
        verify(setOps).remove("s", "a");

        when(setOps.members("s")).thenReturn(null);
        assertThat(store.members("s")).isEmpty();
    }

    @Test
    @DisplayName("set 写失败 → 降级，add/remove/members 在内存里继续工作")
    void setOperationsFallBackToMemory() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("set down")).when(setOps).add("s", "a");

        store.addToSet("s", "a");
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);

        store.addToSet("s", "b");
        assertThat(store.members("s")).containsExactlyInAnyOrder("a", "b");

        store.removeFromSet("s", "a");
        assertThat(store.members("s")).containsExactly("b");

        // 不存在的 key 与不存在的成员都不应抛
        store.removeFromSet("missing", "x");
        assertThat(store.members("missing")).isEmpty();
    }

    @Test
    @DisplayName("members/add/remove 的 Redis 异常各自触发降级")
    void membersAndRemoveFailuresFallBack() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        when(setOps.members("s")).thenThrow(new RuntimeException("members down"));

        assertThat(store.members("s")).isEmpty();
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);

        // 已经是 MEMORY，后面的 remove 不再碰 Redis
        store.removeFromSet("s", "a");
        assertThat(store.members("s")).isEmpty();
    }

    @Test
    @DisplayName("内存模式下 delete 会同时清掉 string/list/set 三种结构")
    void deleteClearsAllStructures() {
        ResilientStore store = new ResilientStore(null);
        store.set("k", "v");
        store.pushList("k", "item");
        store.addToSet("k", "member");

        store.delete("k");

        assertThat(store.get("k")).isNull();
        assertThat(store.rangeList("k", 0, 9)).isEmpty();
        assertThat(store.members("k")).isEmpty();
    }

    @Test
    @DisplayName("内存 list 的容量上限：trimList 之后只剩最新的几条")
    void memoryTrimKeepsNewest() {
        ResilientStore store = new ResilientStore(null);
        for (int i = 1; i <= 5; i++) {
            store.pushList("list", "第" + i + "条");
        }

        store.trimList("list", 3);

        assertThat(store.rangeList("list", 0, 9)).containsExactly("第5条", "第4条", "第3条");
    }

    @Test
    @DisplayName("内存 set 返回的是快照：外部改动不会影响内部状态")
    void memoryMembersReturnsSnapshot() {
        ResilientStore store = new ResilientStore(null);
        store.addToSet("s", "a");

        Set<String> snapshot = store.members("s");
        store.addToSet("s", "b");

        assertThat(snapshot).containsExactly("a");
        assertThat(store.members("s")).hasSize(2);
        assertThat(List.of(store.members("s").toArray())).hasSize(2);
    }

    @Test
    @DisplayName("trimList 在 Redis 上直接 trim，成功时不降级")
    void trimListOnRedis() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);

        store.trimList("list", 5);

        verify(listOps).trim("list", 0, 4L);
        assertThat(store.type()).isEqualTo(ResilientStore.Type.REDIS);
    }

    @Test
    @DisplayName("range/members 在 Redis 返回非 null 时原样透出")
    void redisValuesArePassedThrough() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        when(listOps.range("list", 0, 9)).thenReturn(List.of("a", "b"));
        when(setOps.members("s")).thenReturn(Set.of("a"));

        assertThat(store.rangeList("list", 0, 9)).containsExactly("a", "b");
        assertThat(store.members("s")).containsExactly("a");
    }

    @Test
    @DisplayName("removeFromSet 在 Redis 上抛异常也会降级")
    void removeFromSetFailureFallsBack() {
        StringRedisTemplate template = redisUp();
        ResilientStore store = new ResilientStore(template);
        doThrow(new RuntimeException("remove down")).when(setOps).remove("s", "a");

        store.removeFromSet("s", "a");

        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        assertThat(store.members("s")).isEmpty();
    }

    @Test
    @DisplayName("内存 list 并发左推不丢元素：ArrayDeque 写入必须与读、截断共用一把锁")
    void concurrentPushDoesNotLoseElements() throws Exception {
        ResilientStore store = new ResilientStore(null);
        int threads = 8;
        int perThread = 200;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        var start = new java.util.concurrent.CountDownLatch(1);
        var done = new java.util.concurrent.CountDownLatch(threads * perThread);
        try {
            for (int t = 0; t < threads; t++) {
                int base = t * perThread;
                pool.execute(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int i = 0; i < perThread; i++) {
                        store.pushList("k", String.valueOf(base + i));
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertThat(done.await(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(store.rangeList("k", 0, Integer.MAX_VALUE - 1)).hasSize(threads * perThread);
    }

    @Test
    @DisplayName("内存 list 的 trimList 与 pushList 并发时仍有上限，不会越截越长")
    void concurrentPushAndTrimKeepsBound() throws Exception {
        ResilientStore store = new ResilientStore(null);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        var done = new java.util.concurrent.CountDownLatch(800);
        try {
            for (int t = 0; t < 4; t++) {
                pool.execute(() -> {
                    for (int i = 0; i < 200; i++) {
                        store.pushList("k", "v" + i);
                        store.trimList("k", 10);
                        done.countDown();
                    }
                });
            }
            assertThat(done.await(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        store.trimList("k", 10);
        assertThat(store.rangeList("k", 0, Integer.MAX_VALUE - 1)).hasSizeLessThanOrEqualTo(10);
    }
}
