package org.asura.hutool.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 普通 POJO（getter/setter），Hutool 的 JSONUtil 依赖 JavaBean 约定序列化。
 * record 只有 name() 访问器，会被序列化成 {}，对外接口别用 record 交给 Hutool。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderSummary {
    private String orderNo;
    private String mobileMasked;
}
