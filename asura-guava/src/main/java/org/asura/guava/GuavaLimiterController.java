package org.asura.guava;

import com.google.common.util.concurrent.RateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.TimeUnit;

/**
 * 两种限流写法对照：
 * 1. 手写 RateLimiter：适合单个接口的临时限制，代码直观但不通用；
 * 2. @GuavaLimiter 注解：切面统一处理，不同接口不同 key，拒绝时返回 429。
 */
@Slf4j
@RestController
@RequestMapping("/limit")
public class GuavaLimiterController {

    /** 每秒 2 个令牌，只作用于本类的手写示例 */
    private final RateLimiter manualLimiter = RateLimiter.create(2.0);

    @GetMapping("/manual")
    public String manual() {
        // 最多等 500ms，等不到就拒绝——注意必须是"拒绝"而不是"返回一段友好文案"：
        // 这条链路原来 return 200 + 文案，与 /limit/annotated 的 429 自相矛盾，
        // 网关、埋点、调用方都把被拦下的流量记成成功（40 并发实测：38 个 200）。
        if (!manualLimiter.tryAcquire(500, TimeUnit.MILLISECONDS)) {
            log.warn("手写限流命中，拒绝本次请求");
            throw new RateLimitExceededException("当前排队人数较多，请稍后再试！");
        }
        return "请求成功";
    }

    @GetMapping("/annotated")
    @GuavaLimiter(key = "limit-annotated", permitsPerSecond = 2, timeout = 500, msg = "当前排队人数较多，请稍后再试！")
    public String annotated() {
        return "ok";
    }

    @GetMapping("/custom-msg")
    @GuavaLimiter(key = "limit-custom", permitsPerSecond = 1, timeout = 200, msg = "系统繁忙，请稍后再试！")
    public String customMessage() {
        return "ok";
    }
}
