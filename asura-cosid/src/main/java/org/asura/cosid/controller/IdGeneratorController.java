package org.asura.cosid.controller;

import java.util.List;
import java.util.NoSuchElementException;

import org.asura.cosid.controller.dto.BatchIdView;
import org.asura.cosid.controller.dto.IdView;
import org.asura.cosid.controller.dto.SlotView;
import org.asura.cosid.controller.dto.StrategyView;
import org.asura.cosid.service.IdGeneratorService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分布式 ID 的 HTTP 出口。
 *
 * <p>只有 GET：取号是有副作用的（每调一次消耗一段号），但它是幂等语义上"再调一次也不会出错"的操作，
 * 用 POST 不会带来任何安全收益，反而让"打开页面看一眼"变成需要构造请求体。真要限流就该在网关做，
 * 而不是靠动词。
 *
 * <p>路径分三组：{@code /snowflake*} 是默认生成器，{@code /order} 是带前缀的业务生成器，
 * {@code /machine} 与 {@code /strategies} 是自省端点（排查"这个号是谁发的"）。
 */
@RestController
@RequestMapping("/api/ids")
public class IdGeneratorController {

    private final IdGeneratorService service;

    public IdGeneratorController(IdGeneratorService service) {
        this.service = service;
    }

    /** 默认雪花号（十进制 + base62 文本两个视图）。 */
    @GetMapping("/snowflake")
    public IdView snowflake() {
        return service.next();
    }

    /**
     * 批量取号，{@code count} 由 Service 校验（1..{@link IdGeneratorService#MAX_BATCH}）。
     *
     * <p>不挂 {@code @Min}/{@code @Max}：Boot 4 里方法参数约束的落点是
     * {@code HandlerMethodValidationException}，要再写一个 handler 才能保持错误体一致；
     * 而这里只有一条区间规则，直接在 Service 判并抛 {@code IllegalArgumentException} 更短，
     * 400 的文案也由同一处统一发出。
     */
    @GetMapping("/snowflake/batch")
    public BatchIdView batch(@RequestParam(defaultValue = "10") int count) {
        return service.batch(count);
    }

    /** 订单号：同一个雪花号加 {@code O-} 前缀，演示 codec 的 prefix 能力。 */
    @GetMapping("/order")
    public IdView order() {
        return service.nextOrder();
    }

    /**
     * 当前实例的机器号租约。
     *
     * <p>没开租约机器号时回 404 而不是 200+空体：这个端点的语义是"给我看你的槽位"，
     * 没有槽位就是没有这个资源，前端按 4xx 走"本部署未启用"的分支比解析空对象更省事。
     */
    @GetMapping("/machine")
    public SlotView machine() {
        return service.slot().orElseThrow(() -> new NoSuchElementException("当前部署没有启用租约机器号（cosid.machine.leased 未开启或租约已失效）"));
    }

    /** 全部生成器的静态描述。 */
    @GetMapping("/strategies")
    public List<StrategyView> strategies() {
        return service.strategies();
    }
}