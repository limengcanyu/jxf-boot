package org.asura.caffeine.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 商品仓储只读：两个内置商品 + 查不到返回 null + 回源计数。
 *
 * <p>它存在的意义是让 {@code goodsCache} 有可观测的回源动作；没有 `loadCount`，
 * "商品缓存到底命中没命中"只能靠看日志猜。</p>
 */
class GoodsRepositoryTest {

    private final GoodsRepository repository = new GoodsRepository();

    @Test
    @DisplayName("内置两个商品，未知 id 返回 null")
    void findById() {
        assertThat(repository.findById(100L).getGoodsName()).isEqualTo("机械键盘");
        assertThat(repository.findById(100L).getPrice()).isEqualByComparingTo(new BigDecimal("499.00"));
        assertThat(repository.findById(101L).getGoodsName()).isEqualTo("人体工学椅");
        assertThat(repository.findById(9999L)).isNull();
    }

    @Test
    @DisplayName("回源计数：查一次加一次，reset 归零")
    void countsLoads() {
        repository.resetLoadCount();
        assertThat(repository.loadCount()).isZero();

        repository.findById(100L);
        repository.findById(9999L);

        assertThat(repository.loadCount()).isEqualTo(2);

        repository.resetLoadCount();
        assertThat(repository.loadCount()).isZero();
    }
}