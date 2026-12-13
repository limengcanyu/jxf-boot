package org.asura.i18n.startup;

import org.asura.i18n.enums.BusinessStatusEnum;
import org.asura.i18n.enums.BusinessTypeEnum;
import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.enums.I18nEnum;
import org.asura.i18n.support.I18nTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * {@link EnumCodeValidator}：启动阶段拦"枚举编码在资源里没有文案"。
 *
 * <p>它的盲区（资源全是问号也能过）由 MessageBundleTest 负责，这里只测拦截逻辑本身。
 */
class EnumCodeValidatorTest {

    private final EnumCodeValidator validator = new EnumCodeValidator();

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
    @DisplayName("三个枚举文案齐全时校验通过，不抛异常")
    void allCodesPresent() {
        assertThatCode(() -> validator.run(mock(ApplicationArguments.class)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("工具类没初始化（取不到 MessageSource）时，所有 code 都算缺失，启动直接失败")
    void failsFastWhenNothingCanBeResolved() {
        I18nTestSupport.reset();

        assertThatThrownBy(() -> validator.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("以下枚举缺少国际化文案")
                .hasMessageContaining("BusinessStatusEnum.SUCCESS");
    }

    @Test
    @DisplayName("findMissing 对真实枚举返回空")
    void findMissingReturnsEmptyForRealEnums() {
        assertThat(EnumCodeValidator.findMissing(BusinessStatusEnum.class)).isEmpty();
        assertThat(EnumCodeValidator.findMissing(BusinessTypeEnum.class)).isEmpty();
        assertThat(EnumCodeValidator.findMissing(CommonErrorEnum.class)).isEmpty();
    }

    @Test
    @DisplayName("findMissing 输出「类名.常量 -> code」，方便直接定位")
    void findMissingDescribesGaps() {
        List<String> missing = EnumCodeValidator.findMissing(BadEnum.class);

        assertThat(missing).containsExactly(
                "BadEnum.BROKEN -> enum.not.exists",
                "BadEnum.ALSO_BROKEN -> enum.also.not.exists");
    }

    /** 两个资源里不存在的 key，用来验证缺文案的格式。 */
    private enum BadEnum implements I18nEnum {
        BROKEN("enum.not.exists"),
        ALSO_BROKEN("enum.also.not.exists");

        private final String code;

        BadEnum(String code) {
            this.code = code;
        }

        @Override
        public String getMessageCode() {
            return code;
        }
    }

}