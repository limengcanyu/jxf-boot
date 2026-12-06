package org.asura.mybatisplus.sharding.jdbc.dao.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.spring.activerecord.Model;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * <p>
 * 
 * </p>
 *
 * @author Rock.Jiang
 * @since 2018-05-25
 */
@Data
@Accessors(chain = true)
@TableName("t_order")
public class Order extends Model<Order> {

    private static final long serialVersionUID = 1L;

    @TableId("order_id")
    private Integer orderId;
    @TableField("user_id")
    private Integer userId;
    private String status;


    @Override
    public Serializable pkVal() {
        return this.orderId;
    }

}
