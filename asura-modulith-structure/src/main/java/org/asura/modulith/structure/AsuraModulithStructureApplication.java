package org.asura.modulith.structure;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Spring Modulith 结构示例。
 * <p>
 * 三个模块：用户、订单、库存。订单同步调用用户模块的命名接口校验下单人，
 * 与库存之间只通过事件通信——库存模块不知道"订单服务"这个类的存在。
 */
@EnableAsync
@SpringBootApplication
public class AsuraModulithStructureApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraModulithStructureApplication.class, args);
    }

}
