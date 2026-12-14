package org.asura.hazelcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.boot.SpringApplication;

/**
 * 双节点的两个启动类。
 *
 * <p>它们唯一做的事就是"给这次启动钉一个 profile"（{@code a1} / {@code a2}，各自对应不同的
 * HTTP 端口与 Hazelcast 端口）。用 {@code mockConstruction} 拦下 {@link SpringApplication}
 * 的实例，断言 profile 被设置、args 原样传给 {@code run}——
 * 真启动的话会去连 5701/5702，测试机上就是在和用户自己的进程抢端口。</p>
 *
 * <p>为什么不是 {@code System.setProperty("spring.profiles.active", "a1")}：那是 JVM 全局属性，
 * 同一 JVM 里先跑 A1 再跑 A2，第二个会被第一个盖住；这条断言正是防止有人改回那种写法。</p>
 */
class AsuraHazelcastNodeApplicationsTest {

    @Test
    @DisplayName("A1 带 @SpringBootApplication，启动时追加 a1 profile")
    void a1SetsProfileAndRuns() {
        assertThat(AsuraHazelcastApplicationA1.class.getAnnotation(
                org.springframework.boot.autoconfigure.SpringBootApplication.class)).isNotNull();

        String[] args = {"--server.port=0"};
        try (MockedConstruction<SpringApplication> construction = mockConstruction(SpringApplication.class)) {
            AsuraHazelcastApplicationA1.main(args);

            SpringApplication created = construction.constructed().getFirst();
            verify(created).setAdditionalProfiles("a1");
            verify(created).run(same(args));
        }
    }

    @Test
    @DisplayName("A2 带 @SpringBootApplication，启动时追加 a2 profile")
    void a2SetsProfileAndRuns() {
        assertThat(AsuraHazelcastApplicationA2.class.getAnnotation(
                org.springframework.boot.autoconfigure.SpringBootApplication.class)).isNotNull();

        String[] args = {"--server.port=0"};
        try (MockedConstruction<SpringApplication> construction = mockConstruction(SpringApplication.class)) {
            AsuraHazelcastApplicationA2.main(args);

            SpringApplication created = construction.constructed().getFirst();
            verify(created).setAdditionalProfiles("a2");
            verify(created).run(same(args));
        }
    }

    @Test
    @DisplayName("两个节点各建各的 SpringApplication，不共享实例")
    void eachNodeBuildsItsOwnApplication() {
        try (MockedConstruction<SpringApplication> construction = mockConstruction(SpringApplication.class)) {
            AsuraHazelcastApplicationA1.main(new String[0]);
            AsuraHazelcastApplicationA2.main(new String[0]);

            assertThat(construction.constructed()).hasSize(2);
            verify(construction.constructed().get(0)).setAdditionalProfiles("a1");
            verify(construction.constructed().get(1)).setAdditionalProfiles("a2");
        }
    }

    @Test
    @DisplayName("两个节点类都能直接实例化（构造器无副作用）")
    void constructorsHaveNoSideEffects() {
        assertThat(new AsuraHazelcastApplicationA1()).isNotNull();
        assertThat(new AsuraHazelcastApplicationA2()).isNotNull();
    }
}