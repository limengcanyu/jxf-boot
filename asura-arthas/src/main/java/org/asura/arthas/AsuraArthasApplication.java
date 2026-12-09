package org.asura.arthas;

import org.springframework.boot.SpringApplication;
import org.asura.arthas.config.ArthasSettings;
import org.asura.arthas.config.DemoProperties;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 一个"等着被诊断"的普通服务。
 *
 * <p>模块本身不提供诊断能力——{@code arthas-spring-boot-starter} 负责把 agent attach 进来。
 * 这里提供的是**被诊断对象**：一个有真实调用链、有慢路径、有异常分支的订单定价服务，
 * 配合 README 里的 watch / trace / tt / stack 命令，能看到"线上怎么定位问题"。
 */
@SpringBootApplication
@EnableConfigurationProperties({ArthasSettings.class, DemoProperties.class})
public class AsuraArthasApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraArthasApplication.class, args);
    }
}
