package org.asura.camunda.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import javax.sql.DataSource;

/**
 * 安全配置分两条链：
 * 1. /api/** 走 HTTP Basic + 无状态，给外部系统或前端调用；
 * 2. 其余（Camunda Webapp、actuator）走表单登录 + 会话；本项目未启用 engine-rest 端点。
 *
 * 用户统一存放在业务库的 users/authorities 表，避免"Webapp 一套账号、接口另一套账号"。
 * 生产接入统一身份时，把这里换成 OAuth2 Resource Server / Keycloak 即可，接口层不用改。
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("WORKFLOW_USER"))
                // 显式指定 401 入口：不指定时两条链的 entry point 会合并成一个
                // DelegatingAuthenticationEntryPoint，默认兜底是表单登录的 /login 重定向，
                // 外部调用方拿到 302 会误以为调用成功。
                .httpBasic(basic -> {
                    BasicAuthenticationEntryPoint entryPoint = new BasicAuthenticationEntryPoint();
                    entryPoint.setRealmName("asura-camunda");
                    basic.authenticationEntryPoint(entryPoint);
                });
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain webFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        // /error 必须放开：容器把 4xx/5xx 通过 sendError 转成 ERROR dispatch，
                        // 再次进来若还要认证，就会把"401 未认证""404 路径不存在"统统变成 302 跳登录页。
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/h2-console/**").permitAll()
                        .anyRequest().authenticated())
                .formLogin(Customizer.withDefaults())
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        return http.build();
    }

    @Bean
    public UserDetailsService userDetailsService(DataSource dataSource) {
        return new JdbcUserDetailsManager(dataSource);
    }

    /**
     * 用 DelegatingPasswordEncoder 而不是裸 BCryptPasswordEncoder：
     * 库里存的是带 {id} 前缀的密文（{bcrypt}$2a$...），裸 BCrypt 不会剥前缀，
     * 会把 "{bcrypt}$2a$..." 整串当密文比对，任何密码都认证失败。
     * 换成它之后，将来换算法只改数据前缀，代码不动。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
