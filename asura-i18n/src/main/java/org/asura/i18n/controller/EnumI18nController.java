package org.asura.i18n.controller;

import org.asura.i18n.config.LangParameterLocaleResolver;
import org.asura.i18n.enums.BusinessStatusEnum;
import org.asura.i18n.enums.BusinessTypeEnum;
import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.exception.BusinessException;
import org.asura.i18n.service.AsyncI18nService;
import org.asura.i18n.utils.I18nEnumUtils;
import org.asura.i18n.utils.Result;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 枚举国际化示例。
 *
 * <p>所有接口都支持 {@code ?lang=zh-CN} / {@code ?lang=en} 与 {@code Accept-Language}，
 * 优先级见 {@link LangParameterLocaleResolver}。
 */
@RestController
public class EnumI18nController {

    private final AsyncI18nService asyncI18nService;

    public EnumI18nController(AsyncI18nService asyncI18nService) {
        this.asyncI18nService = asyncI18nService;
    }

    /** 当前请求的 Locale 下，两个枚举的描述。 */
    @GetMapping("/enum-desc")
    public Result<String> getEnumDesc() {
        return Result.success("状态：" + BusinessStatusEnum.SUCCESS.getDesc()
                + " | 类型：" + BusinessTypeEnum.PAY.getDesc());
    }

    /** 带占位符的文案：{@code {0}} {@code {1}} 由 MessageFormat 填充。 */
    @GetMapping("/enum-desc-param")
    public Result<String> getEnumDescWithParam(@RequestParam String operate,
                                               @RequestParam String orderNo,
                                               @RequestParam Integer amount) {
        return Result.success(BusinessStatusEnum.SUCCESS_WITH_PARAM.getDescWithArgs(operate, orderNo)
                + " | " + BusinessTypeEnum.PAY_WITH_PARAM.getDescWithArgs(amount));
    }

    /** 批量取描述。 */
    @GetMapping("/enum-desc-list")
    public Result<List<String>> getEnumDescList() {
        return Result.success(I18nEnumUtils.getDescList(Arrays.asList(BusinessStatusEnum.values())));
    }

    /** 异常也要国际化：{@code GlobalExceptionHandler} 重新按当前 Locale 取一遍文案。 */
    @GetMapping("/enum-exception")
    public Result<String> testException() {
        throw new BusinessException(CommonErrorEnum.PARAM_ERROR);
    }

    /**
     * 显式指定语言，不影响当前请求的 Locale。
     *
     * <p>原来的实现是 {@code Locale.of(lang)}：{@code lang} 传 null 直接 NPE，
     * 传 {@code zh-CN} 则拼出一个没有对应资源的 Locale，只能拿到 code。现在走统一的
     * {@link LangParameterLocaleResolver#parse(String)}。
     */
    @GetMapping("/enum-desc-lang")
    public Result<String> getEnumDescByLang(@RequestParam(required = false) String lang) {
        Locale locale = LangParameterLocaleResolver.parse(lang);
        if (locale == null) {
            locale = LangParameterLocaleResolver.DEFAULT_LOCALE;
        }
        String[] text = new String[1];
        I18nEnumUtils.withLocale(locale, () -> text[0] = BusinessStatusEnum.FAILED.getDesc());
        return Result.success("指定语言 " + locale + "：" + text[0]);
    }

    /** 在 {@code @Async} 线程里取文案，用来验证"非 Web 线程也能拿到正确的语言"。 */
    @GetMapping("/enum-desc-async")
    public Result<String> getEnumDescAsync() {
        Locale locale = LocaleContextHolder.getLocale();
        String text = asyncI18nService.describeAsync(locale).join();
        return Result.success("异步线程返回：" + text + "（线程 " + Thread.currentThread().getName() + " 派发）");
    }

}