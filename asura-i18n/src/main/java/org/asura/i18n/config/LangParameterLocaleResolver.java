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
        String normalized = tag.trim().replace('_', '-');
        // 不能写成 split("-")[0]：tag 为 "-" 或 "--" 时 split 返回空数组，取 [0] 直接抛
        // ArrayIndexOutOfBoundsException，于是 ?lang=- 这种畸形入参会变成 500。
        int dash = normalized.indexOf('-');
        String language = (dash >= 0 ? normalized.substring(0, dash) : normalized).toLowerCase(Locale.ROOT);
        for (Locale supported : SUPPORTED) {
            if (supported.getLanguage().equals(language)) {
                return supported;
            }
        }
        return null;
    }

    /**
     * 解析 {@code Accept-Language}，取**权重最高**的可匹配语言。
     *
     * <p>形如 {@code "zh-CN,zh;q=0.9,en;q=0.8"}。按 RFC 9110 §12.5.4，{@code q} 是偏好权重，
     * 客户端真正最想要的是 q 最大的那个，跟书写顺序无关。原来的实现是"按出现顺序返回第一个
     * 能匹配的"，于是 {@code "en;q=0.1,zh-CN;q=0.9"} 会返回 en——和客户端的意思正好相反。
     *
     * <p>规则：不写 q 视为 {@code 1.0}；{@code q=0} 表示明确不要，跳过；
     * 畸形 q 当作没写；权重相同时保留先出现的那个。
     */
    @Nullable
    private static Locale parseAcceptLanguage(@Nullable String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Locale best = null;
        double bestWeight = -1.0d;
        for (String part : header.split(",")) {
            String[] segments = part.trim().split(";");
            Double quality = quality(segments);
            if (quality != null && quality == 0.0d) {
                continue;
            }
            Locale matched = parse(segments[0]);
            if (matched == null) {
                continue;
            }
            double weight = quality == null ? 1.0d : quality;
            if (weight > bestWeight) {
                best = matched;
                bestWeight = weight;
            }
        }
        return best;
    }

    /**
     * 取分段里的 {@code q} 权重：没有写、或写坏了都返回 {@code null}（当作没写）。
     */
    @Nullable
    private static Double quality(String[] segments) {
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i].trim();
            if (!segment.startsWith("q=")) {
                continue;
            }
            try {
                return Double.parseDouble(segment.substring(2).trim());
            } catch (NumberFormatException ignored) {
                // 畸形的 q 值当作没写
                return null;
            }
        }
        return null;
    }

}