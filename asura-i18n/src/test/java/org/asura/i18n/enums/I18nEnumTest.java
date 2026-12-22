package org.asura.i18n.enums;

import org.asura.i18n.support.I18nTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link I18nEnum} 的默认方法：当前 Locale 取文案、占位符、显式 Locale、编码有效性。
 *
 * <p>{@code getDesc(Locale)} 曾经写错成"withLocale 之后再去取"，拿到的永远是英文；
 * 这里断言显式语言真的生效，并且不把调用线程的 Locale 改掉。
 */
class I18nEnumTest {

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
    @DisplayName("getDesc 跟着 LocaleContextHolder 走")
    void getDescFollowsCurrentLocale() {
        assertThat(BusinessStatusEnum.SUCCESS.getDesc()).isEqualTo("Success");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(BusinessStatusEnum.SUCCESS.getDesc()).isEqualTo("成功");
    }

    @Test
    @DisplayName("getDescWithArgs 填充 {0} {1}，不留占位符")
    void getDescWithArgsFillsPlaceholders() {
        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));

        String text = BusinessStatusEnum.SUCCESS_WITH_PARAM.getDescWithArgs("pay", "A1001");

        assertThat(text).isEqualTo("操作pay成功，订单号：A1001").doesNotContain("{0}", "{1}");
    }

    @Test
    @DisplayName("getDesc(Locale) 真的按指定语言取，且不污染当前线程的 Locale")
    void getDescWithExplicitLocale() {
        assertThat(BusinessStatusEnum.SUCCESS.getDesc(Locale.of("zh", "CN"))).isEqualTo("成功");
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("getDesc(Locale) 的 Locale 不能为 null")
    void getDescWithNullLocaleIsRejected() {
        assertThatThrownBy(() -> BusinessStatusEnum.SUCCESS.getDesc(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Locale");
    }

    @Test
    @DisplayName("messageCode 为 null 的枚举，getDesc/getDescWithArgs 都抛 NPE")
    void nullCodeIsRejected() {
        assertThatThrownBy(BrokenEnum.NO_CODE::getDesc).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BrokenEnum.NO_CODE.getDescWithArgs("x")).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("三个真实枚举的每个常量都能在资源文件里找到文案")
    void allRealEnumsAreValid() {
        List<Class<? extends I18nEnum>> types = List.of(BusinessStatusEnum.class, BusinessTypeEnum.class,
                CommonErrorEnum.class);

        for (Class<? extends I18nEnum> type : types) {
            for (I18nEnum item : type.getEnumConstants()) {
                assertThat(item.isCodeValid())
                        .as("%s 的文案缺失", item)
                        .isTrue();
            }
        }
    }

    @Test
    @DisplayName("资源里缺 key 时 isCodeValid 为 false（退回 code 等于 code）")
    void missingKeyIsInvalid() {
        assertThat(BrokenEnum.MISSING_KEY.isCodeValid()).isFalse();
    }

    @Test
    @DisplayName("取文案抛异常时 isCodeValid 吞掉异常返回 false，不让启动校验炸掉")
    void exceptionDuringResolveMakesCodeInvalid() {
        I18nTestSupport.reset();

        assertThat(BrokenEnum.MISSING_KEY.isCodeValid()).isFalse();
        // code 为 null 时 getDesc 抛 NPE，校验方法必须自己吞掉
        assertThat(BrokenEnum.NO_CODE.isCodeValid()).isFalse();
    }

    @Test
    @DisplayName("三个枚举的 messageCode 与资源 key 一一对应")
    void messageCodesAreStable() {
        assertThat(Arrays.stream(BusinessStatusEnum.values()).map(I18nEnum::getMessageCode))
                .containsExactly("enum.status.success", "enum.status.failed", "enum.status.success.param");
        assertThat(Arrays.stream(BusinessTypeEnum.values()).map(I18nEnum::getMessageCode))
                .containsExactly("enum.type.pay", "enum.type.refund", "enum.type.pay.param");
        assertThat(Arrays.stream(CommonErrorEnum.values()).map(I18nEnum::getMessageCode))
                .containsExactly("enum.error.system", "enum.error.param",
                        "enum.error.path-not-found", "enum.error.method", "enum.error.media-type");
    }

    @Test
    @DisplayName("没 override httpStatus 的枚举默认 500，要 4xx 必须显式标注")
    void defaultHttpStatusIs500() {
        assertThat(BrokenEnum.MISSING_KEY.httpStatus()).isEqualTo(500);
        assertThat(CommonErrorEnum.PARAM_ERROR.httpStatus()).isEqualTo(400);
        assertThat(CommonErrorEnum.PATH_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(CommonErrorEnum.METHOD_NOT_ALLOWED.httpStatus()).isEqualTo(405);
        assertThat(CommonErrorEnum.UNSUPPORTED_MEDIA_TYPE.httpStatus()).isEqualTo(415);
        assertThat(CommonErrorEnum.SYSTEM_ERROR.httpStatus()).isEqualTo(500);
    }

    @Test
    @DisplayName("文案是空白串时 isCodeValid 为 false，空文案等于没翻译")
    void blankTextIsInvalid() {
        I18nTestSupport.install(stubSource("   "));

        assertThat(BrokenEnum.MISSING_KEY.isCodeValid()).isFalse();
    }

    @Test
    @DisplayName("文案整份是问号乱码时 isCodeValid 为 false")
    void questionMarkTextIsInvalid() {
        I18nTestSupport.install(stubSource("???"));

        assertThat(BrokenEnum.MISSING_KEY.isCodeValid()).isFalse();
    }

    @Test
    @DisplayName("文案只有部分问号（前半正常）时仍算有效，不误伤正常文本")
    void partiallyQuestionedTextIsStillValid() {
        I18nTestSupport.install(stubSource("成功？"));

        assertThat(BrokenEnum.MISSING_KEY.isCodeValid()).isTrue();
    }

    /** 固定返回一段文案的 MessageSource，用来构造资源文件坏掉的各种形态。 */
    private static MessageSource stubSource(String text) {
        return new MessageSource() {
            @Override
            public String getMessage(String code, Object[] args, String defaultMessage, Locale locale) {
                return text;
            }

            @Override
            public String getMessage(String code, Object[] args, Locale locale) {
                return text;
            }

            @Override
            public String getMessage(MessageSourceResolvable resolvable, Locale locale) {
                return text;
            }
        };
    }

    /** messageCode 为空 / 资源里没有的两种坏枚举。 */
    private enum BrokenEnum implements I18nEnum {
        NO_CODE(null),
        MISSING_KEY("enum.test.missing");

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