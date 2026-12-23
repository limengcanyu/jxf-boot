package org.asura.auto.configuration.other;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 自动配置的属性。
 *
 * <p>用 record + 构造绑定，属性不可变；默认值写在 {@link DefaultValue} 上，配置文件里不写也能起。</p>
 *
 * <p>这里<b>没有</b> {@code enabled} 字段。开关由 {@link OtherAutoConfiguration} 上的
 * {@code @ConditionalOnProperty} 直接读原始属性判断——多一个同名字段，就多一处"真值"，
 * 总有一天会和条件的实际行为对不上（属性里写着 true，Bean 却没装配）。</p>
 *
 * @param greeting 打招呼用的前缀，默认 {@code Hello}
 */
@ConfigurationProperties("asura.other")
public record OtherProperties(
        @DefaultValue("Hello") String greeting) {
}
