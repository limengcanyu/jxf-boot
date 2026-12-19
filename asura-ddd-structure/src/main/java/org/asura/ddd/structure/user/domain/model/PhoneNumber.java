package org.asura.ddd.structure.user.domain.model;

import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.util.regex.Pattern;

/**
 * 电话号码值对象。
 * <p>
 * 用 record 而不是普通类：值对象的意义是"按值相等"，手写 equals/hashCode 只会给未来埋坑。
 * 校验放在构造器里，所以只要拿到实例就一定是合法的，调用方不需要再判断。
 *
 * @param countryCode 国家/区号，如 {@code +86}
 * @param number      号码本体，7~15 位数字
 */
public record PhoneNumber(String countryCode, String number) {

    private static final Pattern COUNTRY_CODE = Pattern.compile("\\+\\d{1,4}");
    private static final Pattern NUMBER = Pattern.compile("\\d{7,15}");

    public PhoneNumber {
        if (countryCode == null || !COUNTRY_CODE.matcher(countryCode).matches()) {
            throw new BadRequestException("区号格式不正确，应形如 +86：" + countryCode);
        }
        if (number == null || !NUMBER.matcher(number).matches()) {
            throw new BadRequestException("电话号码应为 7~15 位数字：" + number);
        }
    }

    public static PhoneNumber ofChina(String number) {
        return new PhoneNumber("+86", number);
    }

    @Override
    public String toString() {
        return countryCode + number;
    }
}
