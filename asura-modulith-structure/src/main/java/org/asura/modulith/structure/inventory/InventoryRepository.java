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
     * @return 影响行数，0 表示库存不足或商品不存在
     */
    public int decrease(long productId, int quantity) {
        return jdbc.sql("UPDATE product SET stock = stock - :quantity WHERE id = :id AND stock >= :quantity")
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
