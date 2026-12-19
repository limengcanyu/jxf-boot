package org.asura.test.container;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.testcontainers.lifecycle.Startable;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 基类共用的两段逻辑：软失败启动、地址回落。
 *
 * <p>这 11 个基类被全仓 60 多个 IT 继承，而它们的可执行行几乎全在"起容器"里——不起 Docker 就测不到。
 * 把这两段逻辑抽到 {@link ContainerSupport} 之后，至少"起不来时会不会抛、没容器时用不用兜底"
 * 这两件事能被断言，而不是靠"在某人机器上碰巧没 Docker 时才发现"。</p>
 */
class ContainerSupportTest {

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(ContainerSupportTest.class);

    @Test
    @DisplayName("起得来就返回容器，并且只 start 一次")
    void tryStartReturnsStartedContainer() {
        FakeContainer container = new FakeContainer();

        FakeContainer started = ContainerSupport.tryStart(() -> container, "测试容器", LOG);

        assertThat(started).isSameAs(container);
        assertThat(container.starts).isEqualTo(1);
    }

    @Test
    @DisplayName("start 抛异常时返回 null 而不是把异常甩给测试类")
    void tryStartSwallowsStartFailure() {
        FakeContainer container = new FakeContainer();
        container.failure = new IllegalStateException("Cannot connect to the Docker daemon");

        // 关键：不能抛。抛了的话 @Testcontainers(disabledWithoutDocker = true) 来不及跳过，整个类红。
        assertThat(ContainerSupport.tryStart(() -> container, "测试容器", LOG)).isNull();
    }

    @Test
    @DisplayName("构造容器就失败（镜像名非法）时同样返回 null")
    void tryStartSwallowsFactoryFailure() {
        Supplier<FakeContainer> factory = () -> {
            throw new IllegalArgumentException("Illegal image name");
        };

        assertThat(ContainerSupport.tryStart(factory, "测试容器", LOG)).isNull();
    }

    @Test
    @DisplayName("工厂返回 null 时走兜底：别让 NPE 冒到测试类")
    void tryStartHandlesNullFromFactory() {
        // 显式给类型参数：返回 null 时 T 推不出来，assertThat 会落到 Predicate 那组重载上
        assertThat(ContainerSupport.<FakeContainer>tryStart(() -> null, "测试容器", LOG)).isNull();
    }

    @Test
    @DisplayName("trySupply 不负责 start：多容器场景由调用方自己启动")
    void trySupplyDoesNotStartAnything() {
        FakeContainer container = new FakeContainer();

        assertThat(ContainerSupport.trySupply(() -> container, "测试容器", LOG)).isSameAs(container);
        assertThat(container.starts).isZero();
    }

    @Test
    @DisplayName("trySupply 失败同样返回 null")
    void trySupplySwallowsFailure() {
        assertThat(ContainerSupport.<FakeContainer>trySupply(() -> {
            throw new IllegalStateException("Network 建不出来");
        }, "测试容器", LOG)).isNull();
    }

    @Test
    @DisplayName("容器为 null 时用兜底地址，且不去碰取值逻辑")
    void valueOrUsesFallbackWhenContainerMissing() {
        AtomicBoolean asked = new AtomicBoolean(false);

        String value = ContainerSupport.valueOr(null, () -> {
            asked.set(true);
            return "容器地址";
        }, "127.0.0.1:6379");

        assertThat(value).isEqualTo("127.0.0.1:6379");
        // 兜底时若还是调了一下取值，那个 lambda 在真实基类里就是 "REDIS.getHost()" —— 立刻 NPE
        assertThat(asked).isFalse();
    }

    @Test
    @DisplayName("容器存在时用容器给的地址")
    void valueOrUsesContainerValueWhenPresent() {
        String value = ContainerSupport.valueOr(new Object(), () -> "172.17.0.2:32768", "127.0.0.1:6379");

        assertThat(value).isEqualTo("172.17.0.2:32768");
    }

    /** 只实现 start/stop 的假容器：{@link Startable} 就这两个方法。 */
    private static final class FakeContainer implements Startable {

        private RuntimeException failure;
        private int starts;

        @Override
        public void start() {
            starts++;
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void stop() {
            // 测试里不需要
        }
    }

}