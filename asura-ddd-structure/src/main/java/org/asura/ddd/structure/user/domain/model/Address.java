package org.asura.ddd.structure.user.domain.model;

import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.util.regex.Pattern;

/**
 * 收货地址值对象。
 * <p>
 * 与订单的 {@code ShippingAddress} 结构相同但刻意分成两个类型：用户改自己的地址，
 * 不应该顺带改掉历史订单上的收货地址——那属于两段不同的业务事实。
 */
public record Address(String province, String city, String district, String detail, String zipCode) {

    private static final Pattern ZIP_CODE = Pattern.compile("\\d{6}");

    public Address {
        requireText(province, "省份");
        requireText(city, "城市");
        requireText(district, "区县");
        requireText(detail, "详细地址");
        if (zipCode == null || !ZIP_CODE.matcher(zipCode).matches()) {
            throw new BadRequestException("邮编应为 6 位数字：" + zipCode);
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(field + "不能为空");
        }
    }

    @Override
    public String toString() {
        return province + city + district + detail;
    }
}
