package org.asura.hazelcast.controller;

import java.util.List;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.cluster.Member;
import org.asura.hazelcast.dto.ClusterResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 集群自检。
 *
 * <p>排查"数据为什么不共享"时第一个该请求的接口：{@code size} 一直是 1，
 * 说明两个进程根本没组成集群（多数是 Hazelcast 配置没换成 cluster 版，或者端口没顺延成功）。
 */
@RestController
@RequestMapping("/api/cluster")
public class ClusterController {

    private final HazelcastInstance hazelcastInstance;

    public ClusterController(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = hazelcastInstance;
    }

    @GetMapping
    public ClusterResponse view() {
        List<String> members = hazelcastInstance.getCluster().getMembers().stream()
                .map(Member::getSocketAddress)
                .map(Object::toString)
                .toList();
        return new ClusterResponse(
                hazelcastInstance.getConfig().getClusterName(),
                members.size(),
                hazelcastInstance.getCluster().getLocalMember().getUuid().toString().substring(0, 8),
                members);
    }
}