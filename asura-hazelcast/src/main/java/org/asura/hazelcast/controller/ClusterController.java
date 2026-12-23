package org.asura.hazelcast.controller;

import org.asura.hazelcast.dto.ClusterResponse;
import org.asura.hazelcast.service.CounterService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 集群自检。
 *
 * <p>排查"数据为什么不共享"时第一个该请求的接口：{@code size} 一直是 1，
 * 说明两个进程根本没组成集群（多数是 Hazelcast 配置没换成 cluster 版，或者端口没顺延成功）。
 *
 * <p>这里只经 {@link CounterService} 读集群信息，不直接注入 {@code HazelcastInstance}：
 * 成员 id 的 {@code substring(0, 8)} 以前在这个类和 service 里各写一份，
 * 改缩进长度时容易只改一处，响应里的 {@code local} 和 {@code member} 就对不上了。
 */
@RestController
@RequestMapping("/api/cluster")
public class ClusterController {

    private final CounterService counterService;

    public ClusterController(CounterService counterService) {
        this.counterService = counterService;
    }

    @GetMapping
    public ClusterResponse view() {
        return new ClusterResponse(
                counterService.clusterName(),
                counterService.memberCount(),
                counterService.localMemberId(),
                counterService.memberAddresses());
    }
}
