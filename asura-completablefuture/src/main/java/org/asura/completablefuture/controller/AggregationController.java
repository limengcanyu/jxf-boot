package org.asura.completablefuture.web;

import org.asura.completablefuture.service.AsyncOrchestrator;
import org.asura.completablefuture.service.DemoRemoteService;
import org.asura.completablefuture.service.DemoRemoteService.Product;
import org.asura.completablefuture.service.DemoRemoteService.Review;
import org.asura.completablefuture.service.DemoRemoteService.Stock;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * 商品详情聚合：三个下游并行调用，总耗时取决于最慢的一个。
 * 串行大约 240ms，并行大约 100ms。
 */
@RestController
@RequestMapping("/api/products")
public class AggregationController {

    private final AsyncOrchestrator orchestrator;
    private final DemoRemoteService remote;

    public AggregationController(AsyncOrchestrator orchestrator, DemoRemoteService remote) {
        this.orchestrator = orchestrator;
        this.remote = remote;
    }

    public record ProductDetail(Product product, Stock stock, List<Review> reviews, long costMillis) {
    }

    @GetMapping("/{id}")
    public ProductDetail detail(@PathVariable Long id) {
        long start = System.currentTimeMillis();

        List<Supplier<Object>> tasks = List.of(
                () -> remote.queryProduct(id),
                () -> remote.queryStock(id),
                () -> remote.queryReviews(id));

        List<Object> results = orchestrator.parallel(tasks, Duration.ofSeconds(2));

        return new ProductDetail(
                (Product) results.get(0),
                (Stock) results.get(1),
                castReviews(results.get(2)),
                System.currentTimeMillis() - start);
    }

    @SuppressWarnings("unchecked")
    private static List<Review> castReviews(Object value) {
        return (List<Review>) value;
    }
}
