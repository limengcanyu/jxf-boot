package org.asura.hazelcast.dto;

/**
 * 计数器响应。
 *
 * <p>把 {@code member} 和 {@code cluster} 一起带出来，是为了让"两个节点读到同一个值"这件事
 * 在 curl 输出里就能看出来：值相同、member 不同，说明确实读的是同一份分布式数据，
 * 而不是各自进程里的本地变量。
 *
 * @param name    计数器名
 * @param value   当前值
 * @param member  处理这次请求的节点（本地成员 uuid 前 8 位）
 * @param cluster 集群名
 */
public record CounterResponse(String name, long value, String member, String cluster) {
}