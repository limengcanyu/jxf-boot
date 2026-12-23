package org.asura.admin.client;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 被监控端。
 *
 * <p>本类不带 {@code @EnableAdminServer} —— 被监控端不该自己也是一个监控端。
 * 早期版本这里是靠 {@code --spring.profiles.active=client} 跑同一个启动类起的，
 * 结果 8159 端口上也是一个完整的 Spring Boot Admin（首页、{@code /instances} 全在）。
 *
 * <p>这里<b>不再</b>排除 {@code UserDetailsServiceAutoConfiguration}：被监控端的 {@code /actuator}
 * 现在有 Basic 认证，账号来自 {@code spring.security.user.*}（见 {@code application-client.yml}），
 * 监控端用 {@code spring.boot.admin.instance-auth.default-*} 里的同一对凭据去探测。
 * 早先版本把这条自动配置排除掉、再给整个应用放行，结果是任何人（不需要任何凭据）都能
 * {@code POST /actuator/loggers} 改掉被监控应用的日志级别——比"打印随机密码"严重得多。
 * 鉴权与放行规则见 {@link org.asura.admin.client.config.ClientSecurityConfig}。
 */
@SpringBootApplication
public class AsuraAdminClientApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AsuraAdminClientApplication.class);
        application.setAdditionalProfiles("client");
        application.run(args);
    }

}