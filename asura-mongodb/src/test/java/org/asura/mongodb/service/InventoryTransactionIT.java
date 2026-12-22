package org.asura.mongodb.service;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 跨文档事务的真实行为验证（副本集容器）。
 *
 * <p>重点在第二条：目标商品不存在时，<b>源商品已经 save 过的库存必须回滚</b>。
 * 只测"成功路径"等于没测事务。</p>
 */
@SpringBootTest
class InventoryTransactionIT extends AbstractMongoIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
    }

    @Test
    @DisplayName("库存转移成功后两个商品都被更新")
    void shouldTransferStock() {
        Product source = productRepository.save(new Product("源商品", "外设", new BigDecimal("10.00"), 50, List.of()));
        Product target = productRepository.save(new Product("目标商品", "外设", new BigDecimal("10.00"), 5, List.of()));

        inventoryService.transfer(source.getId(), target.getId(), 20);

        assertThat(productRepository.findById(source.getId()).orElseThrow().getStock()).isEqualTo(30);
        assertThat(productRepository.findById(target.getId()).orElseThrow().getStock()).isEqualTo(25);
    }

    @Test
    @DisplayName("目标商品不存在时整体回滚，源库存不变")
    void shouldRollbackWhenTargetMissing() {
        Product source = productRepository.save(new Product("源商品", "外设", new BigDecimal("10.00"), 50, List.of()));

        assertThatThrownBy(() -> inventoryService.transfer(source.getId(), "missing-id", 20))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("目标商品不存在");

        assertThat(productRepository.findById(source.getId()).orElseThrow().getStock()).isEqualTo(50);
    }

    @Test
    @DisplayName("库存不足时直接失败，不产生任何写入")
    void shouldRejectInsufficientStock() {
        Product source = productRepository.save(new Product("源商品", "外设", new BigDecimal("10.00"), 3, List.of()));
        Product target = productRepository.save(new Product("目标商品", "外设", new BigDecimal("10.00"), 0, List.of()));

        assertThatThrownBy(() -> inventoryService.transfer(source.getId(), target.getId(), 10))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("库存不足");

        assertThat(productRepository.findById(source.getId()).orElseThrow().getStock()).isEqualTo(3);
        assertThat(productRepository.findById(target.getId()).orElseThrow().getStock()).isZero();
    }
}