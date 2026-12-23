package org.asura.auto.configuration.other;

import java.util.Objects;

/**
 * 自动配置装配出来的示例 Bean。
 *
 * <p>它没有任何注解——不是 {@code @Component}，靠 {@link OtherAutoConfiguration} 里的 {@code @Bean} 方法创建。
 * 这一点很重要：本包不在启动类的组件扫描范围内，能被装配上就说明自动配置真的生效了。</p>
 */
public class OtherGreeter {

    private final OtherProperties properties;

    public OtherGreeter(OtherProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    /**
     * 按配置的前缀打招呼。
     *
     * <p>用 {@link String#strip()} 而不是 {@link String#trim()}：{@code trim()} 只去 {@code <= U+0020} 的字符，
     * 全角空格（{@code U+3000}）去不掉，而判空用的 {@link String#isBlank()} 认为它是空白——两套口径不一致，
     * 结果就是「名字看着是空的，拼出来却带着一串隐形空格」。</p>
     *
     * @param name 名字，为 {@code null} 时用 {@code world}
     * @return 例如 {@code Hello, world}
     */
    public String greet(String name) {
        String target = name == null || name.isBlank() ? "world" : name.strip();
        return properties.greeting() + ", " + target;
    }

    /**
     * @return 当前生效的属性
     */
    public OtherProperties properties() {
        return properties;
    }
}