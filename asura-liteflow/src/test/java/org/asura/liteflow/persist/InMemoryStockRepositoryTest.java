package org.asura.liteflow.persist;

import org.asura.liteflow.domain.StockItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内存库存是"演示用的数据库"，但它承担了并发扣减的正确性。
 * 关键在两点：扣减要么全成要么不成（不能出现负库存），回滚要能加回去。
 */
class InMemoryStockRepositoryTest {

    private InMemoryStockRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryStockRepository();
    }

    @Test
    @DisplayName("三条种子数据，含一条可用量为 0 的，用来演示库存不足")
    void seeds() {
        assertThat(repository.find("SKU-1")).get()
                .extracting(StockItem::available).isEqualTo(10);
        assertThat(repository.find("SKU-3")).get()
                .extracting(StockItem::available).isEqualTo(0);
        assertThat(repository.find("SKU-404")).isEmpty();
    }

    @Test
    @DisplayName("库存够就扣、不够一分不扣（不能扣成负数）")
    void deductIsAllOrNothing() {
        assertThat(repository.deduct("SKU-1", 4)).isTrue();
        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(6);

        assertThat(repository.deduct("SKU-1", 7)).isFalse();
        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(6);
    }

    @Test
    @DisplayName("扣到刚好为 0 是允许的；再扣一次就失败")
    void deductToExactlyZero() {
        assertThat(repository.deduct("SKU-2", 3)).isTrue();
        assertThat(repository.find("SKU-2").orElseThrow().available()).isZero();
        assertThat(repository.deduct("SKU-2", 1)).isFalse();
    }

    @Test
    @DisplayName("不存在的 sku 扣减返回 false，不抛异常")
    void deductUnknownSkuIsFalse() {
        assertThat(repository.deduct("SKU-404", 1)).isFalse();
    }

    @Test
    @DisplayName("回滚把库存加回去；不存在的 sku 直接忽略")
    void restoreAddsBack() {
        repository.deduct("SKU-1", 3);

        repository.restore("SKU-1", 3);
        repository.restore("SKU-404", 5);

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
    }

    @Test
    @DisplayName("reset 把库存恢复成种子值——IT 之间共用单例，不 reset 会互相污染")
    void resetRestoresSeeds() {
        repository.deduct("SKU-1", 9);

        repository.reset();

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
        assertThat(repository.find("SKU-2").orElseThrow().available()).isEqualTo(3);
    }
}
