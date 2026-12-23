package org.asura.admin.client.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 被监控端的鉴权。
 *
 * <p>本模块的 pom 里 {@code spring-boot-starter-security} 是给监控端用的，但两个 jar 共享同一份
 * classpath，所以被监控端也会被套上一层默认的登录页。这里给出一条自己的 filter chain，
 * 用 HTTP Basic 保护所有端点（含 {@code /actuator}）。
 *
 * <p><b>为什么不能"全部放行"：</b>被监控端的 actuator 不只是"读"，它还能"写"——
 * {@code POST /actuator/loggers/xxx} 改日志级别（实测匿名请求返回 204、级别真的从 INFO 变成
 * DEBUG），换个暴露的端点就是 {@code shutdown}。放开等于把"改线上应用运行参数"的能力交给
 * 任何能连上端口的人；{@code show-details: always} 的 health 详情还带着磁盘路径这类内部信息。
 * 早先版本靠"删掉默认登录页"解决了 SBA 探测不到端点的问题，代价是整站裸奔。
 *
 * <p>监控端怎么探测一个有 Basic 的实例：配置
 * {@code spring.boot.admin.instance-auth.default-user-name / default-password}，
 * SBA 会给发往实例的每个请求加上这个 Basic 头（见 {@code application-server.yml}）。
 *
 * <p>CSRF 仍然关掉：调用方是 SBA 服务端（机器），没有"第三方站点借浏览器 cookie 发请求"
 * 的场景；而给 actuator 的写操作再加 token 的话，SBA 就调不动了。
 */
@Configuration
public class ClientSecurityConfig {

    @Bean
    SecurityFilterChain clientFilterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .build();
    }

}