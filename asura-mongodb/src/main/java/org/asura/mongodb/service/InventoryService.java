package org.asura.mongodb.service;

import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跨文档事务示例：把库存从一个 SKU 转移到另一个。
 *
 * <p><b>前提</b>：MongoDB 的 multi-document 事务只在<b>副本集或分片集群</b>上可用。
 * 单节点 standalone 会直接报
 * "Transaction numbers are only allowed on a replica set member or mongos"。
 * 本地验证请用 {@code docker run -d -p 27017:27017 mongo:7 --replSet rs0} 再 {@code rs.initiate()}。</p>
 *
 * <p><b>默认行为</b>：只对 {@code RuntimeException} 回滚。业务里如果抛受检异常，
 * 必须写 {@code @Transactional(rollbackFor = Exception.class)}。</p>
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private final ProductRepository productRepository;

    public InventoryService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    /**
     * 扣减源商品库存并加到目标商品。
     * 目标不存在时抛出异常，<b>源商品的扣减也会回滚</b>。
     */
    @Transactional(rollbackFor = Exception.class)
    public void transfer(String fromId, String toId, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("转移数量必须大于 0");
        }
        if (fromId.equals(toId)) {
            // 同一个文档先扣后加：中间那次 save 会让 @Version 自增，第二次 save 拿到的是旧版本，
            // 要么撞 OptimisticLockingFailureException，要么看起来"什么都没变"却多了一次写入
            throw new IllegalArgumentException("源商品与目标商品不能相同: " + fromId);
        }
        // 源/目标不存在是 404、库存不足是 409。原来两者都是 IllegalStateException，
        // 统一落到 500「系统内部错误」：调用方拿着一个根本不存在的 id 也会以为服务端挂了
        Product from = productRepository.findById(fromId)
                .orElseThrow(() -> new ProductNotFoundException(fromId, "源商品"));
        if (from.getStock() < quantity) {
            throw new InsufficientStockException(fromId, from.getStock(), quantity);
        }
        from.setStock(from.getStock() - quantity);
        productRepository.save(from);
        log.debug("扣减库存 from={} stock={}", fromId, from.getStock());

        // 故意放在扣减之后：目标不存在时验证第一步确实回滚
        Product to = productRepository.findById(toId)
                .orElseThrow(() -> new ProductNotFoundException(toId, "目标商品"));
        // 溢出会让库存变成负数，而库存检查对负数永远放行
        to.setStock(Math.addExact(to.getStock(), quantity));
        productRepository.save(to);
        log.debug("增加库存 to={} stock={}", toId, to.getStock());
    }
}