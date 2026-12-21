package org.asura.ddd.structure.shared.time;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 领域层取"现在"的唯一入口。
 *
 * <p>为什么不让各处直接 {@code Instant.now()}：它返回纳秒精度，而 MySQL 的 {@code TIMESTAMP}
 * 默认只存到秒。于是同一个字段出现了两种形状——创建响应里是 {@code 2026-12-21T10:10:47.126155Z}，
 * 用同一份数据读回来却是 {@code 2026-12-21T10:10:12Z}。客户端只要按字符串比对，就会得出
 * "创建完立刻读，值变了"的结论。
 *
 * <p>口径定在**毫秒**：够细（一次请求不会落在同一毫秒里还看不出先后），又能被
 * {@code TIMESTAMP(3)} 原样存回，写进去和读出来永远同一个形状。
 *
 * <p>需要可注入时间的地方（例如测试要固定时钟）请改成传 {@link java.time.Clock}，
 * 不要在这个类里加静态可变字段——那会让并行测试互相污染。
 */
public final class DomainTime {

    private DomainTime() {
    }

    /** 当前时刻，已截断到毫秒，与库表 {@code TIMESTAMP(3)} 精度一致。 */
    public static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
