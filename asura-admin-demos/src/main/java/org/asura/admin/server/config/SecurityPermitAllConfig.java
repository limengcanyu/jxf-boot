package org.asura.admin.server.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 监控端（server profile）保持无鉴权访问。
 * 本模块与 client 侧共享 spring-boot-starter-security 依赖，
 * 若不放开，Spring Boot Admin 首页与 /instances 会返回 401。
 */
@Configuration
public class SecurityPermitAllConfig {

    @Bean
    protected SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests((authorize) -> authorize.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable()).build();
    }

}
