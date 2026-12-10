package org.asura.i18n.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.web.servlet.LocaleResolver;

import java.util.List;
import java.util.Locale;

/**
 * 按「{@code lang} 参数 → {@code Accept-Language} 请求头 → 默认语言」的顺序决定 Locale。
 *
 * <p>为什么要自己写：Spring 自带的 {@code AcceptHeaderLocaleResolver} 只看请求头，
 * 前端想用 {@code ?lang=zh-CN} 切语言就没法做；而 {@code SessionLocaleResolver} 要写 session，
 * 对无状态接口不合适。原来这段逻辑写在一个匿名内部类里，没法单测，现在抽出来。
 *
 * <p>这个类只负责"算出用哪个 Locale"，不碰 {@code LocaleContextHolder}。
 * 原来在 {@code resolveLocale} 里顺手 {@code setLocale} 是错的——那件事由
 * {@code DispatcherServlet} 在每个请求上做，resolver 里再设一遍，等于把上一次请求的
 * 残留值当成本次结果，线程复用时尤其容易串。
 */
public class LangParameterLocaleResolver implements LocaleResolver {

    /** 支持的语言。顺序即 {@code Accept-Language} 平局时的优先级。 */
    public static final List<Locale> SUPPORTED = List.of(Locale.of("en"), Locale.of("zh", "CN"));

    public static final Locale DEFAULT_LOCALE = Locale.of("en");

    public static final String PARAM_NAME = "lang";

    @NonNull
    @Override
    public Locale resolveLocale(@NonNull HttpServletRequest request) {
        Locale fromParam = parse(request.getParameter(PARAM_NAME));
        if (fromParam != null) {
            return fromParam;
        }
        Locale fromHeader = parseAcceptLanguage(request.getHeader("Accept-Language"));
        return fromHeader != null ? fromHeader : DEFAULT_LOCALE;
    }

    @Override
    public void setLocale(@NonNull HttpServletRequest request, @Nullable HttpServletResponse response,
                          @Nullable Locale locale) {
        // 无状态实现：语言只在本次请求内生效，不写 session、不写 cookie。
        // 想让 ?lang=zh-CN 记住，换成 SessionLocaleResolver 或 CookieLocaleResolver。
    }

    /**
     * 把一个语言标记（{@code zh}、{@code zh-CN}、{@code en_US}）映射到支持列表里的某一项。
     * 只比语言部分，{@code zh-TW} 也会落到 {@code zh-CN}——示例里没有繁体资源，
     * 有的话应该在这里加。
     */
    @Nullable
    public static Locale parse(@Nullable String tag) {
        if (tag == null || tag.isBlank()) {
            return null;
        }
        String language = tag.trim().replace('_', '-').split("-")[0].toLowerCase(Locale.ROOT);
        for (Locale supported : SUPPORTED) {
            if (supported.getLanguage().equals(language)) {
                return supported;
            }
        }
        return null;
    }

    /**
     * 解析 {@code Accept-Language}，返回第一个能匹配上的语言。
     * 形如 {@code "zh-CN,zh;q=0.9,en;q=0.8"}；{@code q=0} 表示明确不要，跳过。
     */
    @Nullable
    private static Locale parseAcceptLanguage(@Nullable String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        for (String part : header.split(",")) {
            String[] segments = part.trim().split(";");
            if (hasZeroQuality(segments)) {
                continue;
            }
            Locale matched = parse(segments[0]);
            if (matched != null) {
                return matched;
            }
        }
        return null;
    }

    private static boolean hasZeroQuality(String[] segments) {
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i].trim();
            if (!segment.startsWith("q=")) {
                continue;
            }
            try {
                if (Double.parseDouble(segment.substring(2).trim()) == 0.0d) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                // 畸形的 q 值当作没写，继续看下一个语言
            }
        }
        return false;
    }

}