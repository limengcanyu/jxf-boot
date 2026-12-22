package org.asura.i18n.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

import java.io.IOException;
import java.util.Locale;

/**
 * 给每个响应打上语言标记，并声明响应随 {@code Accept-Language} 变化。
 *
 * <p>缺这两条头时，同一个 URL 会返回不同语言的内容，但没有任何东西告诉中间层这件事：
 * 浏览器磁盘缓存、nginx 的 {@code proxy_cache}、CDN 都按 URL 做缓存键，第一个中文客户端
 * 把 {@code {"code":404,"msg":"路径不存在：/x"}} 缓存下来，后面英文客户端拿到的就是中文。
 * 这种串语言只会出现在"有缓存"的环境里，本地 {@code curl} 永远复现不出来。
 *
 * <ul>
 *   <li>{@code Vary: Accept-Language}——告诉缓存"这货按这个头分版本"；</li>
 *   <li>{@code Content-Language}——告诉客户端这次实际给的是哪种语言。</li>
 * </ul>
 *
 * <p>为什么用 Filter 而不是拦截器：{@code HandlerInterceptor#postHandle} 在 {@code @ExceptionHandler}
 * 处理 404/500 时根本不执行，而错误响应恰恰是最需要标语言的那种；{@code afterCompletion} 又太晚，
 * {@code Content-Length} 已经写好，头改不动了。Filter 在 {@code chain.doFilter} 之前设，
 * 覆盖所有出口（含 404、405、静态资源）。
 *
 * <p>{@code Vary} 用追加而不是覆盖：已有别的 {@code Vary}（比如 {@code Accept-Encoding}）时不能丢。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class I18nResponseHeaderFilter extends OncePerRequestFilter {

    public static final String VARY_HEADER = "Vary";

    public static final String ACCEPT_LANGUAGE_HEADER = "Accept-Language";

    public static final String CONTENT_LANGUAGE_HEADER = "Content-Language";

    private final LocaleResolver localeResolver;

    public I18nResponseHeaderFilter(LocaleResolver localeResolver) {
        this.localeResolver = localeResolver;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        appendVary(response);
        // 这里解析一次、DispatcherServlet 稍后再解析一次。resolver 是无状态的纯函数，
        // 两次结果必然相同，而把 Locale 塞进 request attribute 让两处共享，反而多一条隐形契约。
        Locale locale = localeResolver.resolveLocale(request);
        response.setHeader(CONTENT_LANGUAGE_HEADER, locale.toLanguageTag());
        filterChain.doFilter(request, response);
    }

    private void appendVary(HttpServletResponse response) {
        String existing = response.getHeader(VARY_HEADER);
        if (existing == null || existing.isBlank()) {
            response.setHeader(VARY_HEADER, ACCEPT_LANGUAGE_HEADER);
            return;
        }
        // 已经声明过就不再追加：重复的 Vary 值没有害处但会让响应头越来越长，且不利于对比
        if (existing.toLowerCase(Locale.ROOT).contains(ACCEPT_LANGUAGE_HEADER.toLowerCase(Locale.ROOT))) {
            return;
        }
        response.setHeader(VARY_HEADER, existing + ", " + ACCEPT_LANGUAGE_HEADER);
    }
}