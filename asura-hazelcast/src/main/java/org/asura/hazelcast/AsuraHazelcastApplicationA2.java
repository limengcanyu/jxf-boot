package org.asura.hazelcast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 双节点里的第 2 个（HTTP 8182，Hazelcast 5702）。
 *
 * <p>与 A1 用同一份 {@code my-hazelcast-cluster.yaml}：Hazelcast 端口 auto-increment 到 5702，
 * 再靠 member-list 找到 5701，两个进程组成两成员集群。
 */
@SpringBootApplication
public class AsuraHazelcastApplicationA2 {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AsuraHazelcastApplicationA2.class);
        application.setAdditionalProfiles("a2");
        application.run(args);
    }
}