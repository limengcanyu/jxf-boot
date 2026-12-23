package org.asura.mybatisplus.sharding.jdbc.domain;

/**
 * 分片键 → 落点的唯一换算处。
 *
 * <p>规则文件里 {@code ds_${user_id % 2}} / {@code t_order_${order_id % 2}} 是这份代码的镜像，
 * 改一处必须改另一处。把它收在一个类里，是为了避免同一个概念在三处各写一遍：
 * {@code OrderService.listByUser} 校验正数、{@code ShardInspectionService.dataSourceOf} 不校验，
 * 于是同一个 {@code userId = -1} 在一个接口上是 400、在另一个接口上返回一个根本不存在的数据源名
 * {@code ds_-1}。
 *
 * <p><b>为什么必须是正数</b>：Java 的 {@code %} 对负数返回负数（{@code -1 % 2 == -1}），
 * ShardingSphere 会拿 {@code ds_-1} 去查数据源，抛 {@code No sharding database route info}，
 * 被 Spring 翻成 {@code DataIntegrityViolationException} → 500。而这是调用方参数写错，400 才准确。
 */
public final class ShardKeys {

    /** 规则文件 {@code ds_${0..1}}。 */
    public static final int DATABASE_COUNT = 2;

    /** 规则文件 {@code t_order_${0..1}}。 */
    public static final int TABLE_COUNT = 2;

    private ShardKeys() {
    }

    /** 库分片键 {@code user_id} → {@code ds_0} / {@code ds_1}。 */
    public static String databaseOf(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId 必须为正数，它是分库键，收到的是 " + userId);
        }
        return "ds_" + (userId % DATABASE_COUNT);
    }

    /** 表分片键 {@code order_id} → {@code t_order_0} / {@code t_order_1}。 */
    public static String tableOf(Long orderId) {
        if (orderId == null || orderId <= 0) {
            throw new IllegalArgumentException("订单 id 必须为正数，它是分表键，收到的是 " + orderId);
        }
        return "t_order_" + (orderId % TABLE_COUNT);
    }
}
