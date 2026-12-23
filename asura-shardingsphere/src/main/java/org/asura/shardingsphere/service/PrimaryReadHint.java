package org.asura.shardingsphere.service;

import java.util.function.Supplier;

import org.apache.shardingsphere.infra.hint.HintManager;

/**
 * 把一个读强制打到主库。
 *
 * <p>读写分离规格下 {@code SELECT} 默认被路由到副本，副本有复制延迟。凡是"这次读的结果要决定接下来
 * 能不能写"的场景（唯一性预检就是典型）都不能读副本：延迟窗口里副本还看不到刚提交的那条，
 * 预检返回"单号可用"，紧接着的写入就多了一条同号订单。
 *
 * <p>实现用 ShardingSphere 的 {@link HintManager#setWriteRouteOnly()}：它是线程级的，放在
 * try-with-resources 里保证 {@code close()} 一定执行——漏掉清理会把同一个线程后续的查询
 * （Tomcat 线程是复用的）持续钉在主库上，读库等于白搭。
 *
 * <p>只分片、不读写分离的规格下这个提示没有对应规则，会被忽略，所以调用点不需要按 profile 分支。
 */
final class PrimaryReadHint {

    private PrimaryReadHint() {
    }

    static <T> T read(Supplier<T> query) {
        try (HintManager hintManager = HintManager.getInstance()) {
            hintManager.setWriteRouteOnly();
            return query.get();
        }
    }
}