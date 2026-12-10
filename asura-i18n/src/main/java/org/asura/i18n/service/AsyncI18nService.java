package org.asura.i18n.service;

import org.asura.i18n.enums.BusinessStatusEnum;
import org.asura.i18n.utils.I18nEnumUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * 在异步线程里取国际化文案。
 *
 * <p>这是"非 Web 环境国际化"最容易出错的地方：{@code LocaleContextHolder} 底层是
 * {@code ThreadLocal}，请求线程设的 Locale 到线程池线程里就没了。两种做法：
 *
 * <ul>
 *   <li><b>显式传参</b>（这里用的）：把 Locale 当普通参数传进来，在任务内部
 *       {@link I18nEnumUtils#withLocale} 包一层。行为确定，不依赖线程创建时机，推荐。</li>
 *   <li><b>inheritable</b>：父线程 {@code LocaleContextHolder.setLocaleContext(ctx, true)}，
 *       子线程继承。只对<b>新建</b>线程有效，线程池里的线程是复用的，继承到的可能是
 *       上一个任务残留的 Locale——所以这里不用它。</li>
 * </ul>
 */
@Service
public class AsyncI18nService {

    @Async
    public CompletableFuture<String> describeAsync(Locale locale) {
        String[] text = new String[1];
        I18nEnumUtils.withLocale(locale, () -> text[0] = BusinessStatusEnum.SUCCESS.getDesc());
        return CompletableFuture.completedFuture(text[0]);
    }

}