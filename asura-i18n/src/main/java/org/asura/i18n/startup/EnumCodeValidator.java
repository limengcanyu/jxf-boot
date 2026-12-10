package org.asura.i18n.startup;

import org.asura.i18n.enums.BusinessStatusEnum;
import org.asura.i18n.enums.BusinessTypeEnum;
import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.enums.I18nEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 启动时检查每个枚举的 messageCode 在资源文件里都有对应文案。
 *
 * <p>缺文案时 {@code MessageSource} 会抛 {@code NoSuchMessageException}，被工具类吞掉后
 * 原样返回 code，界面上就会出现 "enum.status.failed" 这种字符串——这种错误上线后很难发现，
 * 所以在启动阶段直接拦下。
 *
 * <p>这个检查有它的盲区，必须说清楚：它只判断"结果不等于 code"。资源文件里写成一堆
 * {@code ??} 时它一样通过——这个模块的中文 bundle 曾经整份都是问号，而启动日志一直是
 * "所有枚举编码校验通过"。真正能拦住乱码的是测试里的
 * {@code MessageBundleTest}，不是这里。
 */
@Component
public class EnumCodeValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EnumCodeValidator.class);

    private static final List<Class<? extends I18nEnum>> ENUMS = List.of(
            BusinessStatusEnum.class, BusinessTypeEnum.class, CommonErrorEnum.class);

    @Override
    public void run(ApplicationArguments args) {
        List<String> missing = new ArrayList<>();
        for (Class<? extends I18nEnum> type : ENUMS) {
            missing.addAll(findMissing(type));
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("以下枚举缺少国际化文案：" + missing);
        }
        log.info("枚举国际化编码校验通过，共 {} 个枚举", ENUMS.size());
    }

    static List<String> findMissing(Class<? extends I18nEnum> type) {
        return Arrays.stream(type.getEnumConstants())
                .filter(item -> !item.isCodeValid())
                .map(item -> type.getSimpleName() + "." + ((Enum<?>) item).name() + " -> " + item.getMessageCode())
                .toList();
    }

}