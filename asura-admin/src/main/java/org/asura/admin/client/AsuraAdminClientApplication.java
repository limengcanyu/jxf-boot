package org.asura.admin.client;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * 被监控端。
 *
 * <p>本类不带 {@code @EnableAdminServer} —— 被监控端不该自己也是一个监控端。
 * 早期版本这里是靠 {@code --spring.profiles.active=client} 跑同一个启动类起的，
 * 结果 8159 端口上也是一个完整的 Spring Boot Admin（首页、{@code /instances} 全在）。
 *
 * <p>排除 {@code UserDetailsServiceAutoConfiguration} 只是为了不再打印那句
 * "Using generated security password" —— 密码根本没人用，留着会让读者以为被监控端有登录。
 * 请求放行的配置见 {@link org.asura.admin.client.config.ClientSecurityConfig}。
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class AsuraAdminClientApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AsuraAdminClientApplication.class);
        application.setAdditionalProfiles("client");
        application.run(args);
    }

}