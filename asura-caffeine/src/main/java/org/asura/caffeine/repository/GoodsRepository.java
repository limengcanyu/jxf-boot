package org.asura.caffeine.repository;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.asura.caffeine.dto.GoodsDTO;
import org.springframework.stereotype.Repository;

/**
 * 模拟商品库。整改前 {@code getGoodsById} 直接在 service 里 {@code new GoodsDTO(...)}，
 * 于是 "goodsCache" 这个缓存空间没有任何回源动作可观测——命中没命中都是同一个对象，
 * 只能靠看日志猜。加这一层之后，商品缓存和用户缓存一样可以用 loadCount 钉住。
 */
@Repository
public class GoodsRepository {

    private final Map<Long, GoodsDTO> store = new ConcurrentHashMap<>();
    private final AtomicLong loadCount = new AtomicLong();

    public GoodsRepository() {
        store.put(100L, new GoodsDTO(100L, "机械键盘", new BigDecimal("499.00"), 120));
        store.put(101L, new GoodsDTO(101L, "人体工学椅", new BigDecimal("1299.00"), 30));
    }

    public GoodsDTO findById(Long goodsId) {
        loadCount.incrementAndGet();
        return store.get(goodsId);
    }

    public long loadCount() {
        return loadCount.get();
    }

    public void resetLoadCount() {
        loadCount.set(0);
    }
}