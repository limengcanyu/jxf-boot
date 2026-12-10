package org.asura.deploy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 容器化部署示例的唯一入口。
 *
 * <p>早期这个模块里有两个包 {@code org.asura.jib} 和 {@code org.asura.jkube}，
 * 各自一个启动类、一个内容完全相同的 {@code HelloController}——因为最初想演示
 * "同一个应用用 Jib 打镜像"和"用 JKube 打镜像 + 生成 K8s 清单"两条路。
 * 但那两条路的差别只在 pom 里的插件配置，应用代码一个字都不该不同，
 * 因此合并成一个入口，两套插件都指向它。
 */
@SpringBootApplication
public class AsuraDeployApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraDeployApplication.class, args);
    }

}