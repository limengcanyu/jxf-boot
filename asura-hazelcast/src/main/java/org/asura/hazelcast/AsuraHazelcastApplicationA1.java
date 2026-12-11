package org.asura.hazelcast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 双节点里的第 1 个（HTTP 8181，Hazelcast 5701）。
 *
 * <p>用 {@code setAdditionalProfiles} 而不是原来那句
 * {@code System.setProperty("spring.profiles.active", "a1")}：后者改的是 JVM 全局属性，
 * 同一个 JVM 里先跑 A1 再跑 A2，第二个会被第一个的值盖住；打包成 jar 之后也无法用
 * {@code --spring.profiles.active} 覆盖。
 */
@SpringBootApplication
public class AsuraHazelcastApplicationA1 {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AsuraHazelcastApplicationA1.class);
        application.setAdditionalProfiles("a1");
        application.run(args);
    }
}