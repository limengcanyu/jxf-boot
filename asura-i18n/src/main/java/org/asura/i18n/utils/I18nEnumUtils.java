package org.asura.i18n.utils;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import org.asura.i18n.enums.I18nEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 枚举国际化解析工具。
 *
 * <p>枚举上的 {@code getDesc()} 是接口默认方法，调用方（包括枚举常量自己）都不能注入容器，
 * 所以这里用"单例把自己放进静态字段"的方式让静态方法能拿到 {@code MessageSource}。
 * 代价是这个类必须先被容器初始化，纯单元测试里 {@code instance} 是 null——此时原样返回 code，
 * 不会抛异常。
 *
 * <p>耗时统计用 Micrometer 的 {@link Timer}，而不是切面。原来那个
 * {@code @Around("execution(* ...I18nEnumUtils.getDesc(..))")} 从来没生效过：
 * Spring AOP 基于代理，只能拦实例方法，而这两个目标方法都是 {@code static}。
 * 实测在 DEBUG 级别下连续请求三次，一条耗时日志都没有。
 */
@Component
public class I18nEnumUtils {

    private static final Logger log = LoggerFactory.getLogger(I18nEnumUtils.class);

    private static final String TIMER_NAME = "i18n.enum.resolve";

    private static volatile I18nEnumUtils instance;

    /** 没有 actuator 时为 null，此时不计时，功能不受影响。 */
    private static volatile Timer resolveTimer;

    private final MessageSource messageSource;

    public I18nEnumUtils(MessageSource messageSource, ObjectProvider<MeterRegistry> meterRegistry) {
        this.messageSource = messageSource;
        MeterRegistry registry = meterRegistry.getIfAvailable();
        if (registry != null) {
            resolveTimer = Timer.builder(TIMER_NAME)
                    .description("枚举国际化文案解析耗时")
                    .register(registry);
        }
    }

    @PostConstruct
    public void init() {
        instance = this;
        log.info("I18nEnumUtils 初始化完成，默认 Locale：{}", currentLocale());
    }

    public static String getDesc(@NonNull I18nEnum i18nEnum) {
        Objects.requireNonNull(i18nEnum, "I18nEnum 参数不能为空");
        return getDescWithArgs(i18nEnum, null);
    }

    public static String getDescWithArgs(@NonNull I18nEnum i18nEnum, @Nullable Object[] args) {
        Objects.requireNonNull(i18nEnum, "I18nEnum 参数不能为空");
        String code = Objects.requireNonNull(i18nEnum.getMessageCode(),
                () -> "枚举 " + i18nEnum + " 的 messageCode 不能为空");

        I18nEnumUtils holder = instance;
        if (holder == null) {
            log.warn("I18nEnumUtils 尚未初始化（脱离 Spring 容器？），直接返回 code：{}", code);
            return code;
        }
        Timer timer = resolveTimer;
        if (timer != null) {
            return timer.record(() -> holder.resolve(code, args));
        }
        return holder.resolve(code, args);
    }

    public static <T extends I18nEnum> List<String> getDescList(@Nullable List<T> enumList) {
        if (enumList == null || enumList.isEmpty()) {
            return List.of();
        }
        return enumList.stream()
                .filter(Objects::nonNull)
                .map(I18nEnumUtils::getDesc)
                .toList();
    }

    /**
     * 在指定 Locale 下执行一段逻辑，结束后恢复原来的 Locale。
     * 用于"当前线程的 Locale 不对，但这段代码必须以某个语言执行"的场景。
     */
    public static void withLocale(@NonNull Locale locale, @NonNull Runnable task) {
        Objects.requireNonNull(locale, "Locale 参数不能为空");
        Objects.requireNonNull(task, "Runnable 任务不能为空");
        Locale original = currentLocale();
        try {
            LocaleContextHolder.setLocale(locale);
            task.run();
        } finally {
            LocaleContextHolder.setLocale(original);
        }
    }

    private String resolve(String code, @Nullable Object[] args) {
        try {
            return messageSource.getMessage(code, args, currentLocale());
        } catch (Exception e) {
            log.error("获取枚举文案失败，code：{}，args：{}，locale：{}", code, args, currentLocale(), e);
            return code;
        }
    }

    private static Locale currentLocale() {
        Locale locale = LocaleContextHolder.getLocale();
        return locale.getLanguage().isEmpty() ? Locale.of("en") : locale;
    }

}