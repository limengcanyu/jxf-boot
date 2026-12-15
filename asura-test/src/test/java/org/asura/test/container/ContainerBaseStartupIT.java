package org.asura.test.container;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 冒烟：这套基类在真实 Docker 上**真的能把容器拉起来**。
 *
 * <p>为什么值得单独有一条 IT：11 个基类的启动逻辑这一轮被抽成了
 * {@link ContainerSupport#tryStart}，而抽错的表现极其隐蔽——{@code tryStart} 把异常吃掉、
 * 返回 {@code null}，测试类照样"跳过"，`mvn verify` 全绿，只是再也没有人连到真数据库。
 * 只靠单测（假容器）发现不了这种"软失败吃掉真失败"的回归。</p>
 *
 * <p>只挑 redis 与 rabbitmq 两个便宜且快的：目的是验证"启动 + 端口映射"这条链路本身，
 * 不是替各模块跑它们自己的 IT（那些模块会各自起自己的容器）。</p>
 */
class ContainerBaseStartupIT {

    @Test
    @DisplayName("Redis 与 RabbitMQ 基类在真实 Docker 上起得来，且端口真的映射出来了")
    void cheapestBaseClassesReallyStart() throws Exception {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "没有 Docker，跳过");

        GenericContainer<?> redis = container(AbstractRedisIntegrationTest.class, "REDIS");
        GenericContainer<?> rabbit = container(AbstractRabbitIntegrationTest.class, "RABBIT");

        // 不为 null 才说明 tryStart 没把真失败咽下去
        assertThat(redis).as("Redis 基类的容器字段为 null：启动失败被 ContainerSupport 兜底吞掉了").isNotNull();
        assertThat(rabbit).as("RabbitMQ 基类的容器字段为 null：启动失败被 ContainerSupport 兜底吞掉了").isNotNull();

        // 端口映射非 0：证明容器是"起来了"，而不是只 new 了个对象
        assertThat(redis.getMappedPort(6379)).as("Redis 端口没映射：容器没真起来").isPositive();
        assertThat(rabbit.getMappedPort(5672)).as("RabbitMQ 端口没映射：容器没真起来").isPositive();
        assertThat(redis.isRunning()).isTrue();
        assertThat(rabbit.isRunning()).isTrue();
    }

    private static GenericContainer<?> container(Class<?> owner, String field) throws Exception {
        // 触碰 Class 对象触发静态初始化 —— 容器就在那里启动
        Class.forName(owner.getName(), true, owner.getClassLoader());
        Field container = owner.getDeclaredField(field);
        container.setAccessible(true);
        return (GenericContainer<?>) container.get(null);
    }

}