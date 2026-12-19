package org.asura.webflux.service;

import java.util.concurrent.locks.LockSupport;
import org.asura.webflux.domain.Diagnosis;
import org.asura.webflux.domain.RoomProfile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 演示「阻塞调用怎么和响应式共存」。
 *
 * <p>假设要检查机房的磁盘状态，只能用 JDBC 或读本地文件这种阻塞 API。直接在
 * {@code @GetMapping} 返回的 {@code Mono} 里调用它，阻塞的是 Netty 的 event loop 线程——
 * 一个线程扛着成百上千条连接，堵住一个就堵住一片。</p>
 *
 * <p>正确写法就是这两行：{@code Mono.fromCallable(...)} 把调用包成懒执行的 Mono，
 * {@code subscribeOn(Schedulers.boundedElastic())} 把它挪到专门扛阻塞任务的弹性线程池。
 * 池子上限默认是 CPU 核数 × 10，够用且不会无限膨胀。</p>
 *
 * <p>返回体里带上线程名，可以直接看到它跑在 {@code boundedElastic-*} 而不是
 * {@code reactor-http-nio-*}，这比任何注释都有说服力。</p>
 */
@Service
public class DiagnosisService {

    private final RoomCatalog catalog;

    public DiagnosisService(RoomCatalog catalog) {
        this.catalog = catalog;
    }

    public Mono<Diagnosis> inspect(String roomId) {
        RoomProfile profile = catalog.require(roomId);
        long blockingMillis = Math.min(profile.sensorLatencyMillis(), 1000L);

        return Mono.fromCallable(() -> {
                    // 模拟一次 JDBC 查询：这里换成真正的阻塞调用即可，其余代码不动
                    LockSupport.parkNanos(blockingMillis * 1_000_000L);
                    return Diagnosis.of(roomId, Thread.currentThread().getName(), blockingMillis);
                })
                .subscribeOn(Schedulers.boundedElastic());
    }
}
