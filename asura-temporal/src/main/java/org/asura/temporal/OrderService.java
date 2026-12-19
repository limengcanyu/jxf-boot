package org.asura.temporal;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 订单持久化。
 *
 * <p>原来拆成 {@code OrderService} 接口 + {@code OrderServiceImpl} 实现，但实现只有一份、
 * 没有第二个实现者，接口纯属噪音——按本仓库的约定合并成单一类。
 *
 * <p>更新状态时用 {@link UpdateWrapper} 只 {@code SET} 需要的列，而不是像原实现那样塞一个只填了
 * 两个字段的实体去 {@code update(entity, wrapper)}，避免以后给实体加字段时误写库。
 */
@Service
public class OrderService {

    private final OrderInfoMapper orderInfoMapper;

    public OrderService(OrderInfoMapper orderInfoMapper) {
        this.orderInfoMapper = orderInfoMapper;
    }

    /** 创建订单记录，状态为 CREATED。 */
    public void createOrder(String orderId, double amount) {
        OrderInfo info = new OrderInfo();
        info.setOrderId(orderId);
        info.setAmount(amount);
        info.setStatus("CREATED");
        info.setCreateTime(LocalDateTime.now());
        info.setUpdateTime(LocalDateTime.now());
        orderInfoMapper.insert(info);
    }

    /** 更新订单状态。 */
    public void updateStatus(String orderId, String status) {
        updateStatus(orderId, status, null);
    }

    /** 更新订单状态并记录原因（例如失败原因、风控意见）。 */
    public void updateStatus(String orderId, String status, String reason) {
        UpdateWrapper<OrderInfo> wrapper = new UpdateWrapper<OrderInfo>()
                .eq("order_id", orderId)
                .set("status", status)
                .set("update_time", LocalDateTime.now());
        if (reason != null) {
            wrapper.set("reason", reason);
        }
        orderInfoMapper.update(null, wrapper);
    }

    /** 按订单号查询，不存在返回 {@code null}。 */
    public OrderInfo getByOrderId(String orderId) {
        return orderInfoMapper.selectOne(new QueryWrapper<OrderInfo>().eq("order_id", orderId));
    }
}
