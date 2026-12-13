package org.asura.i18n.utils;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.asura.i18n.enums.BusinessStatusEnum;
import org.asura.i18n.enums.I18nEnum;
import org.asura.i18n.support.I18nTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link I18nEnumUtils}：静态单例的三种状态（未初始化 / 有 Timer / 无 Timer）、
 * 缺失 key 的兜底、Locale 的保存与恢复。
 */
class I18nEnumUtilsTest {

    @BeforeEach
    void setUp() {
        I18nTestSupport.install();
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
        I18nTestSupport.reset();
    }

    @Test
    @DisplayName("入参为 null 直接抛 NPE，而不是悄悄返回 null")
    void nullEnumIsRejected() {
        assertThatThrownBy(() -> I18nEnumUtils.getDesc(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("I18nEnum 参数不能为空");
        assertThatThrownBy(() -> I18nEnumUtils.getDescWithArgs(null, new Object[0]))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("messageCode 为 null 的枚举抛 NPE，提示里带枚举名")
    void nullCodeIsRejected() {
        assertThatThrownBy(() -> I18nEnumUtils.getDesc(BrokenEnum.NULL_CODE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("messageCode");
        assertThatThrownBy(() -> I18nEnumUtils.getDescWithArgs(BrokenEnum.NULL_CODE, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("容器没起来时原样返回 code，不抛异常")
    void returnsCodeBeforeInitialization() {
        I18nTestSupport.reset();

        assertThat(I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS)).isEqualTo("enum.status.success");
    }

    @Test
    @DisplayName("按当前 Locale 取文案，占位符由 MessageFormat 填充")
    void resolvesByCurrentLocale() {
        assertThat(I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS)).isEqualTo("Success");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(I18nEnumUtils.getDescWithArgs(BusinessStatusEnum.SUCCESS_WITH_PARAM,
                new Object[]{"pay", "A1001"})).isEqualTo("操作pay成功，订单号：A1001");
    }

    @Test
    @DisplayName("资源里没有的 key 吞掉异常返回 code")
    void missingKeyFallsBackToCode() {
        assertThat(I18nEnumUtils.getDesc(BrokenEnum.MISSING)).isEqualTo("enum.test.missing");
    }

    @Test
    @DisplayName("Locale 语言为空（Locale.ROOT）时按英文取，不落到系统默认语言")
    void blankLanguageUsesEnglish() {
        LocaleContextHolder.setLocale(Locale.ROOT);

        assertThat(I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS)).isEqualTo("Success");
    }

    @Test
    @DisplayName("有 MeterRegistry 时走 Timer 分支，指标里能看到一次记录")
    void recordsTimerWhenRegistryPresent() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        I18nTestSupport.install(I18nTestSupport.messageSource(), registry);

        assertThat(I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS)).isEqualTo("Success");
        assertThat(registry.find("i18n.enum.resolve").timer())
                .isNotNull()
                .satisfies(timer -> assertThat(timer.count()).isEqualTo(1));
    }

    @Test
    @DisplayName("getDescList 对 null/空列表返回空 list，跳过 null 元素")
    void getDescListHandlesNulls() {
        assertThat(I18nEnumUtils.getDescList(null)).isEmpty();
        assertThat(I18nEnumUtils.getDescList(List.of())).isEmpty();

        List<String> descs = I18nEnumUtils.getDescList(
                Arrays.asList(BusinessStatusEnum.SUCCESS, null, BusinessStatusEnum.FAILED));
        assertThat(descs).containsExactly("Success", "Failed");
    }

    @Test
    @DisplayName("withLocale 期间生效，结束后恢复原 Locale")
    void withLocaleRestoresPreviousLocale() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        String[] captured = new String[2];

        I18nEnumUtils.withLocale(Locale.of("zh", "CN"), () -> {
            captured[0] = LocaleContextHolder.getLocale().toString();
            captured[1] = I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS);
        });

        assertThat(captured[0]).isEqualTo("zh_CN");
        assertThat(captured[1]).isEqualTo("成功");
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("任务抛异常也要恢复 Locale，不能把线程污染成别的语言")
    void withLocaleRestoresOnFailure() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);

        assertThatThrownBy(() -> I18nEnumUtils.withLocale(Locale.of("zh", "CN"), () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("withLocale 的两个参数都不能为 null")
    void withLocaleRequiresArguments() {
        assertThatThrownBy(() -> I18nEnumUtils.withLocale(null, () -> {
        })).isInstanceOf(NullPointerException.class).hasMessageContaining("Locale");
        assertThatThrownBy(() -> I18nEnumUtils.withLocale(Locale.ENGLISH, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("Runnable");
    }

    @Test
    @DisplayName("MessageSource 返回的问号乱码原样透出，由调用方判定无效")
    void questionMarkMessageIsReturnedAsIs() {
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), any(Locale.class))).thenReturn("????");
        I18nTestSupport.install(messageSource);

        assertThat(I18nEnumUtils.getDesc(BusinessStatusEnum.SUCCESS)).isEqualTo("????");
        assertThat(BusinessStatusEnum.SUCCESS.isCodeValid()).isFalse();
    }

    /** 用来测 messageCode 缺失与 key 不存在两种情况。 */
    private enum BrokenEnum implements I18nEnum {
        NULL_CODE(null),
        MISSING("enum.test.missing");

        private final String code;

        BrokenEnum(String code) {
            this.code = code;
        }

        @Override
        public String getMessageCode() {
            return code;
        }
    }

}