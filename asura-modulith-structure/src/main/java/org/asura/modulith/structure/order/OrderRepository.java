package org.asura.modulith.structure.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class OrderRepository {

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long userId, long productId, int quantity, OrderStatus status) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO orders (user_id, product_id, quantity, status)
                VALUES (:userId, :productId, :quantity, :status)
                """)
                .param("userId", userId)
                .param("productId", productId)
                .param("quantity", quantity)
                .param("status", status.name())
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入订单后没有拿到自增主键");
        }
        return key.longValue();
    }

    public Optional<OrderRecord> findById(long orderId) {
        return jdbc.sql("""
                SELECT id, user_id, product_id, quantity, status, reject_reason
                  FROM orders WHERE id = :id
                """)
                .param("id", orderId)
                .query((rs, rowNum) -> new OrderRecord(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getLong("product_id"),
                        rs.getInt("quantity"),
                        OrderStatus.valueOf(rs.getString("status")),
                        rs.getString("reject_reason")))
                .optional();
    }

    /**
     * 只允许从 PENDING 流转，其它状态的行匹配不到——避免"已确认的订单被重复结算"。
     *
     * @return 影响行数，0 表示状态已经变了
     */
    public int settle(long orderId, OrderStatus target, String rejectReason) {
        return jdbc.sql("""
                UPDATE orders
                   SET status = :status, reject_reason = :reason
                 WHERE id = :id AND status = 'PENDING'
                """)
                .param("status", target.name())
                .param("reason", rejectReason)
                .param("id", orderId)
                .update();
    }
}
