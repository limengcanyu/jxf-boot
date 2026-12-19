package org.asura.consul.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 从 Consul 读配置。
 *
 * <p>{@code @RefreshScope} 让这个 Bean 在配置变更后重建：Consul 的 KV watch 触发刷新，
 * 下一次调用会用新的 {@code @Value} 解析结果。没有这个注解，注入值在启动后就固定了，
 * 改 KV 得重启才生效。注意 record 不能配 {@code @RefreshScope}——它靠 CGLIB 生成代理，
 * 而 record 是 final 类。</p>
 *
 * <p>默认值刻意写成"未配置"而不是 {@code dev}：连不上 Consul 时返回 {@code dev}，
 * 会被当成真实配置读；返回"未配置"一眼就能看出没读到。</p>
 */
@RestController
@RefreshScope
public class ConfigController {

    @Value("${app.name:未配置}")
    private String appName;

    @Value("${app.env:未配置}")
    private String env;

    /**
     * @return 当前生效的配置，JSON 形式
     */
    @GetMapping("/config")
    public ConfigView config() {
        return new ConfigView(appName, env);
    }

    /**
     * 响应体。
     *
     * @param appName {@code app.name}
     * @param env     {@code app.env}
     */
    public record ConfigView(String appName, String env) {
    }

}