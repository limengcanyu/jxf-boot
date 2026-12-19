package org.asura.modulith.structure.inventory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class InventoryRepository {

    private final JdbcClient jdbc;

    public InventoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 一条 UPDATE 完成"判断 + 扣减"，靠 {@code stock >= quantity} 条件保证不会扣成负数。
     * 拆成"先查再改"会在并发下超卖：两个请求都读到 5，都判断够，然后都扣。
     *
     * <p>{@code :quantity > 0} 这个条件不是多余的：数量为负时 {@code stock >= quantity} 恒成立，
     * {@code stock = stock - (-5)} 会让库存凭空多出来。HTTP 层有 {@code @Min(1)}，但事件监听器
     * 直接收数量，服务层不能假设上游已经校验过。
     *
     * @return 影响行数，0 表示库存不足、商品不存在或数量非法
     */
    public int decrease(long productId, int quantity) {
        return jdbc.sql("""
                UPDATE product SET stock = stock - :quantity
                 WHERE id = :id AND stock >= :quantity AND :quantity > 0
                """)
                .param("quantity", quantity)
                .param("id", productId)
                .update();
    }

    public Optional<Integer> findStock(long productId) {
        return jdbc.sql("SELECT stock FROM product WHERE id = :id")
                .param("id", productId)
                .query(Integer.class)
                .optional();
    }

    public Optional<String> findName(long productId) {
        return jdbc.sql("SELECT name FROM product WHERE id = :id")
                .param("id", productId)
                .query(String.class)
                .optional();
    }
}
