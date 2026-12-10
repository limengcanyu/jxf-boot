package org.asura.admin.client.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 被监控端放行所有请求。
 *
 * <p>本模块的 pom 里 {@code spring-boot-starter-security} 是给监控端用的，但两个 jar 共享同一份
 * classpath，所以被监控端也会被套上一层默认的登录页。实测后果很隐蔽：监控端注册成功、
 * 实例显示 UP，但只能看到一个 {@code health} 端点——因为 {@code /actuator} 索引是 401，
 * SBA 探测不到 {@code info} / {@code metrics} / {@code loggers}，其余功能全空。
 *
 * <p>试过在被监控端 {@code @SpringBootApplication(exclude = SecurityAutoConfiguration.class)}，
 * 不够：{@code UserDetailsServiceAutoConfiguration} 仍会生成一个随机密码并装上默认 filter chain，
 * 日志里照旧打印 "Using generated security password"。所以这里显式给一条最高优先级的放行链。
 *
 * <p>生产环境不要照抄：被监控端的 {@code /actuator} 也该有凭据，配置方式是在监控端
 * {@code spring.boot.admin.instance.auth.*} 里填被监控端的账号密码。
 */
@Configuration
public class ClientSecurityConfig {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain clientPermitAllFilterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .build();
    }

}