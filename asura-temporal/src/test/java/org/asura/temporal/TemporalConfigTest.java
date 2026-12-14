package org.asura.temporal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Temporal 客户端的装配，不启 Spring。
 *
 * <p>{@code WorkflowServiceStubs.newInstance()} 只是建 gRPC 通道，不发请求，
 * 所以这里不需要真实的 temporal server；真要连的时候才需要。</p>
 */
class TemporalConfigTest {

    @Test
    @DisplayName("serviceStubs 能建出来，workflowClient 挂在它上面")
    void clientIsCreatedOnTopOfStubs() {
        TemporalConfig config = new TemporalConfig();
        var stubs = config.serviceStubs();
        try {
            assertThat(stubs).isNotNull();
            assertThat(config.workflowClient(stubs)).isNotNull();
        } finally {
            // 不关掉会留一个 grpc 线程池，测试进程退出前一直占着
            stubs.shutdownNow();
        }
    }
}