package org.asura.hazelcast.service;

import java.util.LinkedHashMap;
import java.util.Map;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import org.springframework.stereotype.Service;

/**
 * 分布式计数器：计数存在 Hazelcast 的 {@code IMap} 里，所有节点读到的都是同一份。
 *
 * <p>用 {@code IMap.merge(k, 1L, Long::sum)} 而不是"读出来 +1 再写回去"：
 * 前者在分区线程上原子执行，两个节点同时自增不会丢计数；后者是典型的 check-then-act，
 * 并发下必然少加。
 *
 * <p>整改前这里是 {@code computePiDecimal(int i)} 里一句 {@code int result = i + 1}，
 * 既不是圆周率也不是计算，唯一作用是往 map 里塞个数，靠 {@code System.out} 打印出来看。
 */
@Service
public class CounterService {

    /** map 名会被拼进 Hazelcast 的分布式对象命名空间，所有节点必须一致 */
    public static final String MAP_NAME = "counters";

    private final HazelcastInstance hazelcastInstance;

    public CounterService(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = hazelcastInstance;
    }

    /**
     * 自增并返回新值。key 不存在时按 1 起算。
     */
    public long increment(String name) {
        return map().merge(name, 1L, Long::sum);
    }

    /**
     * 读取当前值，不存在返回 0。
     */
    public long get(String name) {
        Long value = map().get(name);
        return value == null ? 0L : value;
    }

    /**
     * 清零（不是删除 key，避免后续读返回 null）。
     */
    public long reset(String name) {
        map().set(name, 0L);
        return 0L;
    }

    /**
     * 全部计数器快照。IMap 是分布式结构，这里读到的可能包含别的节点写入的 key。
     */
    public Map<String, Long> snapshot() {
        return new LinkedHashMap<>(map());
    }

    /**
     * 本节点在集群里的短标识，用来在响应里区分"是哪台机器处理的这次请求"。
     */
    public String localMemberId() {
        return hazelcastInstance.getCluster().getLocalMember().getUuid().toString().substring(0, 8);
    }

    public String clusterName() {
        return hazelcastInstance.getConfig().getClusterName();
    }

    public int memberCount() {
        return hazelcastInstance.getCluster().getMembers().size();
    }

    private IMap<String, Long> map() {
        return hazelcastInstance.getMap(MAP_NAME);
    }
}