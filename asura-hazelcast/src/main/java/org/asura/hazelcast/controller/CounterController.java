package org.asura.hazelcast.controller;

import java.util.Map;

import org.asura.hazelcast.dto.CounterResponse;
import org.asura.hazelcast.service.CounterService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分布式计数器接口。
 *
 * <p>整改前的 {@code MathController} 只有一个 {@code @RequestMapping("/math/computePiDecimal")}：
 * 不带 method 等于任何 HTTP 方法都命中同一个方法；方法体里半段是注释掉的 CacheManager 代码，
 * 剩下两个 {@code System.out} 负责"打印缓存里读到了什么"。注解 Javadoc 里还写着
 * {@code localhost:8080}，标着一段早就对不上的输出示例。
 *
 * <p>现在每个方法都显式声明 method，响应里带节点标识，靠"值相同、member 不同"证明是分布式读取。
 */
@RestController
@RequestMapping("/api/counters")
public class CounterController {

    private final CounterService counterService;

    public CounterController(CounterService counterService) {
        this.counterService = counterService;
    }

    /**
     * 自增。同一集群内任意节点调用，结果都累加到同一份计数上。
     */
    @PostMapping("/{name}/increment")
    public CounterResponse increment(@PathVariable String name) {
        return response(name, counterService.increment(name));
    }

    /**
     * 读取当前值，不存在返回 0。
     */
    @GetMapping("/{name}")
    public CounterResponse get(@PathVariable String name) {
        return response(name, counterService.get(name));
    }

    /**
     * 清零。
     */
    @DeleteMapping("/{name}")
    public CounterResponse reset(@PathVariable String name) {
        return response(name, counterService.reset(name));
    }

    /**
     * 全部计数器快照，包含其他节点写入的 key。
     */
    @GetMapping
    public Map<String, Long> snapshot() {
        return counterService.snapshot();
    }

    private CounterResponse response(String name, long value) {
        return new CounterResponse(name, value, counterService.localMemberId(), counterService.clusterName());
    }
}