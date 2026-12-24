package org.asura.cosid.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import me.ahoo.cosid.StringIdGenerator;
import me.ahoo.cosid.lease.SlotLease;
import me.ahoo.cosid.observe.GeneratorInfo;
import me.ahoo.cosid.runtime.CosIdRuntime;
import org.asura.cosid.controller.dto.BatchIdView;
import org.asura.cosid.controller.dto.IdView;
import org.asura.cosid.controller.dto.SlotView;
import org.asura.cosid.controller.dto.StrategyView;
import org.springframework.stereotype.Service;

/**
 * ID 生成的唯一出口：所有端点都从这里取号，不在 Controller 里直接碰 {@code IdGenerator}。
 *
 * <p>为什么用 {@code StringIdGenerator} 而不是分别注入 {@code IdGenerator} 和 codec：
 * cosid 是 record（{@code StringIdGenerator(IdGenerator ids, IdCodec codec)}），
 * {@code ids()} 给号、{@code codec()} 编码**同一个**号，因此一个响应里的 {@code id} 与 {@code text}
 * 必然指向同一张单——分成两次取号会得到两个不同的号，前端对不上账。
 *
 * <p>为什么要按名取生成器（{@code runtime.stringGenerator(name)}）而不是注入 {@code IdGenerator}：
 * {@code default} 之外还有带前缀的 {@code order}，按名取一套代码就能覆盖全部生成器，
 * 新增生成器只改配置、不动这里。
 */
@Service
public class IdGeneratorService {

    /** 业务生成器名，必须与 application.yaml 里 {@code cosid.generators.<name>} 对齐。 */
    public static final String DEFAULT = "default";
    public static final String ORDER = "order";

    /** 单次批量取号的硬上限：雪花号本身很便宜，但响应要序列化成 JSON，无上限等于给内存开洞。 */
    public static final int MAX_BATCH = 1000;

    private final CosIdRuntime runtime;

    public IdGeneratorService(CosIdRuntime runtime) {
        this.runtime = runtime;
    }

    /** 默认雪花号：18 位十进制，前端按 long 收。 */
    public IdView next() {
        return next(DEFAULT);
    }

    /** 订单号：同一个雪花号，额外带 {@code O-} 前缀，用来演示 codec 的 prefix 能力。 */
    public IdView nextOrder() {
        return next(ORDER);
    }

    /**
     * 批量取号。
     *
     * <p>区间在这里判而不是用注解：下界 1（0 个号没有意义）、上界是响应体积约束，
     * 两条都走同一条错误路径（{@code IllegalArgumentException} → 400），错误体只有一种形状。
     */
    public BatchIdView batch(int count) {
        if (count < 1 || count > MAX_BATCH) {
            throw new IllegalArgumentException("count 必须在 1 到 " + MAX_BATCH + " 之间，收到 " + count);
        }
        StringIdGenerator generator = runtime.stringGenerator(DEFAULT);
        List<Long> ids = new ArrayList<>(count);
        List<String> texts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long id = generator.ids().generate();
            ids.add(id);
            texts.add(generator.codec().encode(id));
        }
        return new BatchIdView(ids, texts);
    }

    /**
     * 当前机器号（租约）快照；没启用租约机器号时返回空。
     *
     * <p>{@code runtime.slot()} 为空有两层含义：没启用「租约机器号」策略（例如固定机器号 + Redis 号段），
     * 或者租约已在本地过期但后台还没续上。两种都不算错误，所以返回空由 Controller 翻 404，
     * 而不是抛 500——调用方据此判断"这个部署没开租约"，而不是"服务挂了"。
     */
    public Optional<SlotView> slot() {
        return runtime.slot().map(IdGeneratorService::toView);
    }

    /** 全部生成器的静态描述：名字、策略、存储、细节。用于排查"这个号是谁发的"。 */
    public List<StrategyView> strategies() {
        return runtime.describe().entrySet().stream()
                .map(entry -> toView(entry.getKey(), entry.getValue()))
                .toList();
    }

    private IdView next(String name) {
        StringIdGenerator generator = runtime.stringGenerator(name);
        long id = generator.ids().generate();
        return new IdView(id, generator.codec().encode(id));
    }

    private static SlotView toView(SlotLease lease) {
        return new SlotView(
                lease.namespace(),
                lease.slot(),
                lease.fence(),
                String.valueOf(lease.owner()),
                lease.expiresAt(),
                Math.max(0, lease.expiresAt() - lease.storeNow()),
                lease.floor(),
                lease.ceiling());
    }

    private static StrategyView toView(String name, GeneratorInfo info) {
        Map<String, Object> details = info.details() == null ? Map.of() : Map.copyOf(info.details());
        return new StrategyView(name, info.strategy(), info.store(), details);
    }
}