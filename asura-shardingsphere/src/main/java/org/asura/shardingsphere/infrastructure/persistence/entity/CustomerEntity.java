package org.asura.shardingsphere.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * {@code t_customer} 的持久化对象。
 *
 * <p>{@code mobile} 是<strong>逻辑列</strong>：加密规格下库里只有 {@code mobile_cipher}，
 * ShardingSphere 在改写 SQL 时把列名换掉、参数加密、结果解密，业务代码完全看不到密文。
 */
@TableName("t_customer")
public class CustomerEntity {

    // 单表规则同样没有 keyGenerator，主键交给 MP 生成
    @TableId(value = "customer_id", type = IdType.ASSIGN_ID)
    private Long customerId;

    private String name;

    private String mobile;

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getMobile() {
        return mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile;
    }
}
