package org.asura.mybatisplus.druid.multi.datasource.valeera.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import java.util.Date;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.spring.activerecord.Model;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * <p>
 * 系统订单表
 * </p>
 *
 * @author Rock.Jiang
 * @since 2018-07-24
 */
@Data
@Accessors(chain = true)
@TableName("sys_order")
public class SysOrder extends Model<SysOrder> {

    private static final long serialVersionUID = 1L;

    /**
     * 订单ID
     */
    @TableId(value = "order_id", type = IdType.AUTO)
    private Integer orderId;
    /**
     * 订单编号
     */
    @TableField("order_no")
    private String orderNo;
    /**
     * 下单时间
     */
    @TableField("order_time")
    private Date orderTime;


    @Override
    public Serializable pkVal() {
        return this.orderId;
    }

}
