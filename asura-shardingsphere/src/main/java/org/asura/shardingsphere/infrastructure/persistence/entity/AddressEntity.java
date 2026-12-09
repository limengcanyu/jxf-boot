package org.asura.shardingsphere.infrastructure.persistence.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * {@code t_address} 的持久化对象。广播表：写入时每个物理库各落一条。
 */
@TableName("t_address")
public class AddressEntity {

    // 广播表没有分片层的 keyGenerator，主键交给 MP 自己生成
    @TableId(value = "address_id", type = IdType.ASSIGN_ID)
    private Long addressId;

    private Long userId;

    private String detail;

    public Long getAddressId() {
        return addressId;
    }

    public void setAddressId(Long addressId) {
        this.addressId = addressId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }
}
