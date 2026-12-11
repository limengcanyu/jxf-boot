package org.asura.hazelcast.dto;

import java.util.List;

/**
 * 集群视图，用来肉眼确认"两个进程到底组没组成一个集群"。
 *
 * <p>单机配置下 {@code size} 永远是 1；双节点配置下应当是 2。
 * 这是排查"我起了两台，为什么数据不共享"最快的入口——大多数情况是 size 一直是 1。
 *
 * @param cluster 集群名
 * @param size    成员数
 * @param local   本节点 uuid 前 8 位
 * @param members 全部成员地址
 */
public record ClusterResponse(String cluster, int size, String local, List<String> members) {
}