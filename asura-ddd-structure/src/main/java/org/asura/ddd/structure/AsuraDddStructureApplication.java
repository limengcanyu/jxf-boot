package org.asura.ddd.structure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * DDD 分层结构示例。
 * <p>
 * 三个限界上下文（user / order / inventory），每个上下文内部再分
 * {@code domain}（聚合、值对象、仓储接口）、{@code application}（用例、事务边界）、
 * {@code infrastructure}（MyBatis-Plus 持久化、Controller）。
 * 依赖方向只有一条：infrastructure → application → domain，domain 不认识框架。
 */
@SpringBootApplication
public class AsuraDddStructureApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraDddStructureApplication.class, args);
    }
}
