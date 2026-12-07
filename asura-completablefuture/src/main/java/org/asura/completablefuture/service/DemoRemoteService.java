package org.asura.completablefuture.service;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 模拟三个下游调用，延迟固定，便于观察并行收益。
 */
@Service
public class DemoRemoteService {

    public record Product(Long id, String name, int price) {
    }

    public record Stock(Long productId, int available) {
    }

    public record Review(String user, int score) {
    }

    public Product queryProduct(Long productId) {
        sleep(80);
        return new Product(productId, "示例商品-" + productId, 199);
    }

    public Stock queryStock(Long productId) {
        sleep(100);
        return new Stock(productId, 25);
    }

    public List<Review> queryReviews(Long productId) {
        sleep(60);
        return List.of(new Review("u1", 5), new Review("u2", 4));
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("下游调用被中断", e);
        }
    }
}
