package org.asura.admin.server.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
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
 *
 * <p><b>CSRF token 必须写进 cookie（{@code XSRF-TOKEN}）。</b>控制台前端是纯静态 SPA，
 * 所有写操作（改日志级别、注销实例、登出）都是 axios 发 POST/DELETE。axios 的取值方式是
 * 「读 {@code XSRF-TOKEN} cookie，放进 {@code X-XSRF-TOKEN} 头」——token 只存在
 * {@code HttpSession} 里的话，JS 永远拿不到，控制台能打开、能看，但每个按钮点下去都是 403。
 * 同时要把 request handler 换成明文的 {@link CsrfTokenRequestAttributeHandler}：
 * 默认的 XOR 编码会让「cookie 里的原值」与「服务端期望的值」对不上，一样 403。
 */
@Configuration
public class AdminServerSecurityConfig {

    /** Spring Security 7 移除了 AntPathRequestMatcher，路径匹配统一走 PathPattern。 */
    private static final RequestMatcher INSTANCES =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/instances");

    @Bean
    SecurityFilterChain adminServerFilterChain(HttpSecurity http) throws Exception {
        CookieCsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        // 控制台的静态资源在根路径下，cookie 也必须覆盖整站
        csrfTokens.setCookiePath("/");

        http.authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/assets/**", "/variables.css", "/sba-settings.js",
                                "/favicon.ico", "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .formLogin(Customizer.withDefaults())
                // 登出必须顺手删掉 XSRF-TOKEN cookie：session 销毁后服务端不再认这个 token，
                // 但浏览器还留着它，SPA 会把失效 token 放进 X-XSRF-TOKEN，
                // 拿到的是 403「拒绝访问」而不是 401「请重新登录」——用户看到的是"点了没反应"。
                .logout(logout -> logout
                        .logoutSuccessUrl("/")
                        .deleteCookies("XSRF-TOKEN"))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokens)
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers(INSTANCES))
                // token 是延迟加载的，GET 请求没人调 getToken() 就不会写 cookie
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class);
        return http.build();
    }

}