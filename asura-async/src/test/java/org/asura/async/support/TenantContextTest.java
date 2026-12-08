package org.asura.async.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文跨线程传递是纯线程行为，不需要 Spring——用真实线程池验证一次就够。
 */
class TenantContextTest {

    private final TenantTaskDecorator decorator = new TenantTaskDecorator();

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("同一线程内 set/get/clear 正常")
    void setGetClear() {
        TenantContext.set("tenant-a");
        assertThat(TenantContext.get()).isEqualTo("tenant-a");

        TenantContext.clear();
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("线程被复用时，没有装饰器就读不到提交方的租户")
    void withoutDecoratorContextIsLostOnReusedThread() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            // 先把线程建出来：TransmittableThreadLocal 继承 ThreadLocal，只在"建线程那一刻"拷贝一次
            pool.submit(() -> {
            }).get(2, TimeUnit.SECONDS);

            TenantContext.set("tenant-a");
            String seen = pool.submit(TenantContext::get).get(2, TimeUnit.SECONDS);
            assertThat(seen).isNull();
        }
    }

    @Test
    @DisplayName("经过 TenantTaskDecorator 包装后，工作线程能拿到提交时的租户")
    void decoratorPropagatesContext() throws Exception {
        TenantContext.set("tenant-a");
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            String[] seen = new String[1];
            pool.submit(decorator.decorate(() -> seen[0] = TenantContext.get())).get(2, TimeUnit.SECONDS);

            assertThat(seen[0]).isEqualTo("tenant-a");
        }
    }

    @Test
    @DisplayName("逐个任务快照：第二个任务换了租户，读到新值而不是上一个任务的")
    void contextIsSnapshottedPerTask() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            String[] seen = new String[2];

            TenantContext.set("tenant-a");
            pool.submit(decorator.decorate(() -> seen[0] = TenantContext.get())).get(2, TimeUnit.SECONDS);

            TenantContext.set("tenant-b");
            pool.submit(decorator.decorate(() -> seen[1] = TenantContext.get())).get(2, TimeUnit.SECONDS);

            assertThat(seen[0]).isEqualTo("tenant-a");
            assertThat(seen[1]).isEqualTo("tenant-b");
        }
    }
}