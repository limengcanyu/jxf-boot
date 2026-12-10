package org.asura.admin.server.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 监控端鉴权。
 *
 * <p>Spring Boot Admin 默认没有任何鉴权，而它会把被监控应用的 {@code /actuator} 全部转发出来，
 * 所以在示例里直接配一层 HTTP Basic，免得读者照着抄出一个裸奔的监控台。
 *
 * <p>两个必须放行的口子：
 * <ul>
 *   <li>静态资源（{@code /assets/**} 等）——登录页自己也要加载 js/css。</li>
 *   <li>{@code POST /instances} —— 被监控端注册用的接口，它带的是自己的用户名密码，
 *       不是控制台用户的，走 CSRF 校验会直接 403，实例永远注册不上。</li>
 * </ul>
 */
@Configuration
public class AdminServerSecurityConfig {

    /** Spring Security 7 移除了 AntPathRequestMatcher，路径匹配统一走 PathPattern。 */
    private static final RequestMatcher INSTANCES =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/instances");

    @Bean
    SecurityFilterChain adminServerFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/assets/**", "/variables.css", "/sba-settings.js",
                                "/favicon.ico", "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .formLogin(Customizer.withDefaults())
                .logout(logout -> logout.logoutSuccessUrl("/"))
                .csrf(csrf -> csrf.ignoringRequestMatchers(INSTANCES));
        return http.build();
    }

}