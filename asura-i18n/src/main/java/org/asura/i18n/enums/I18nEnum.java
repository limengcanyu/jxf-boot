package org.asura.i18n.enums;

import org.asura.i18n.utils.I18nEnumUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Locale;
import java.util.Objects;

/**
 * 通用国际化枚举接口
 */
public interface I18nEnum {
    Logger log = LoggerFactory.getLogger(I18nEnum.class);

    /**
     * 获取国际化消息编码（必须非空）
     */
    String getMessageCode();

    /**
     * 这个错误对应的 HTTP 状态码，默认 500。
     *
     * <p>状态码放在枚举里，是为了让"谁的错"这件事只写一次：{@code GlobalExceptionHandler}
     * 和 {@code BusinessException} 都读这里，不会再出现"枚举叫 PARAM_ERROR（参数错，400），
     * 抛出去却是 500 服务故障"。默认 500 是保守选择——未标注的枚举一律按服务端故障处理，
     * 要 4xx 必须显式 override，不会被误当成客户端错误悄悄放过。</p>
     */
    default int httpStatus() {
        return 500;
    }

    /**
     * 自动适配上下文Locale的描述
     */
    default String getDesc() {
        String code = this.getMessageCode();
        Objects.requireNonNull(code, "枚举 " + this + " 的messageCode不能为空");
        return I18nEnumUtils.getDesc(this);
    }

    /**
     * 带动态参数的描述
     */
    default String getDescWithArgs(Object... args) {
        String code = this.getMessageCode();
        Objects.requireNonNull(code, "枚举 " + this + " 的messageCode不能为空");
        return I18nEnumUtils.getDescWithArgs(this, args);
    }

    /**
     * 手动指定Locale的描述
     */
    default String getDesc(Locale locale) {
        Objects.requireNonNull(locale, "Locale 参数不能为空");
        // 注意：文案必须在 withLocale 内部取完再返回。
        // 原来的写法是 withLocale(locale, this::getDesc) 之后 return this.getDesc()，
        // 那时 Locale 已经被恢复成原值，等于指定语言完全无效——传 zh_CN 也会拿到英文。
        String[] text = new String[1];
        I18nEnumUtils.withLocale(locale, () -> text[0] = this.getDesc());
        return text[0];
    }

    /**
     * 校验编码是否有效（存在于资源文件）
     */
    default boolean isCodeValid() {
        try {
            String desc = this.getDesc();
            // 只判断"文案 != code"是不够的：资源文件编码坏了会取到 "??"，那也"不等于 code"。
            // 实测 messages_zh_CN.properties 整份是问号时，这个校验一直是全绿。
            return !desc.equals(this.getMessageCode()) && !desc.isBlank() && !desc.chars().allMatch(c -> c == '?');
        } catch (Exception e) {
            log.error("校验枚举[{}]编码有效性失败", this, e);
            return false;
        }
    }
}

