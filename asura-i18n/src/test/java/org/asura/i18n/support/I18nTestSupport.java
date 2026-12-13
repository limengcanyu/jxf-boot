package org.asura.i18n.support;

import io.micrometer.core.instrument.MeterRegistry;
import org.asura.i18n.utils.I18nEnumUtils;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.lang.reflect.Field;

/**
 * 单测里装配 {@link I18nEnumUtils} 的工具。
 *
 * <p>这个类是"静态单例 + 静态 Timer"的实现，纯单测拿不到容器，只能手动灌
 * {@code instance}。所有读写都走反射，并且每次 {@link #install()} 前先清一遍静态字段，
 * 避免上一个测试类留下的 Timer/MessageSource 影响本次断言。
 */
public final class I18nTestSupport {

    private I18nTestSupport() {
    }

    /** 与 application.yml 里 spring.messages.* 对齐的真实资源。 */
    public static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        source.setUseCodeAsDefaultMessage(false);
        return source;
    }

    public static I18nEnumUtils install() {
        return install(messageSource(), null);
    }

    public static I18nEnumUtils install(MessageSource messageSource) {
        return install(messageSource, null);
    }

    public static I18nEnumUtils install(MessageSource messageSource, MeterRegistry registry) {
        reset();
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        if (registry != null) {
            beanFactory.registerSingleton("meterRegistry", registry);
        }
        I18nEnumUtils utils = new I18nEnumUtils(messageSource,
                beanFactory.getBeanProvider(MeterRegistry.class));
        utils.init();
        return utils;
    }

    /** 清掉静态单例与静态 Timer，模拟"容器还没起来"。 */
    public static void reset() {
        setStatic("instance", null);
        setStatic("resolveTimer", null);
    }

    private static void setStatic(String name, Object value) {
        try {
            Field field = I18nEnumUtils.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("重置 I18nEnumUtils." + name + " 失败", e);
        }
    }

}