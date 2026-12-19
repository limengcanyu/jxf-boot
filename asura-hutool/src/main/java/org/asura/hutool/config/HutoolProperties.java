package org.asura.hutool.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 本模块全部可配置项。
 *
 * <p>原先用 {@code @Value("${asura.hutool.aes-key}")} 直接注到 service 构造器：只有一个配置项时最省事，
 * 但雪花 ID 的 workerId/datacenterId 和多实例部署有关系，也必须能配——再加两个 {@code @Value}
 * 就散了。集中到一个 properties 类，校验也只在一个地方做。
 *
 * <p>不标 {@code @Component}：由启动类上的 {@code @EnableConfigurationProperties} 显式引入，
 * "这个类是不是 bean" 就不会藏在包扫描路径里。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "asura.hutool")
public class HutoolProperties {

    /** AES 密钥，必须是 16/24/32 字节（UTF-8）。没有默认值，缺了就启动失败 */
    private String aesKey;

    /** 雪花 ID 机器号，0~31。多实例部署必须各不相同，否则会发出重复 ID */
    private long workerId = 1;

    /** 雪花 ID 数据中心号，0~31 */
    private long datacenterId = 1;

    /** 订单号前缀，与雪花 ID 拼接 */
    private String orderNoPrefix = "SO";
}