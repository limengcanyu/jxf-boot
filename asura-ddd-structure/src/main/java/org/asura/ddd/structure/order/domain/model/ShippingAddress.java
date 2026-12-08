package org.asura.ddd.structure.order.domain.model;

import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.util.regex.Pattern;

/**
 * 收货地址快照。
 * <p>
 * 刻意与用户模块的 {@code Address} 分成两个类型：用户改自己的地址，不该改动历史订单。
 */
public record ShippingAddress(String province, String city, String district, String detail, String zipCode) {

    private static final Pattern ZIP_CODE = Pattern.compile("\\d{6}");

    public ShippingAddress {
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
            throw new BadRequestException("收货地址的" + field + "不能为空");
        }
    }
}
