package org.asura.test.container;

import org.slf4j.Logger;
import org.testcontainers.lifecycle.Startable;

import java.util.function.Supplier;

/**
 * 容器基类的两段公共逻辑：**软失败启动** 与 **地址回落**。
 *
 * <p>这两个模式原本在 11 个基类里各复制了一份，而它们正是"只在别人机器上炸"的那部分：</p>
 *
 * <ol>
 *   <li><b>软失败</b>：容器起不来时返回 {@code null} 而不是抛异常，测试交给
 *       {@code @Testcontainers(disabledWithoutDocker = true)} 跳过。但失败必须留一条 error 日志——
 *       万一是有 Docker 而镜像拉不下来，测试会悄悄去连本地端口，只看到一堆连接被拒绝却查不到原因。</li>
 *   <li><b>地址回落</b>：容器为 {@code null} 时给本地默认地址。写反了（有容器却用本地、没容器却取
 *       {@code getHost()}）的表现是 NPE 或连到空端口，两种都不好查。</li>
 * </ol>
 *
 * <p>抽出来的另一个好处是这两段现在能被单测覆盖：基类的可执行行几乎全在"起容器"里，
 * 不起 Docker 就测不到，逻辑留一份在可测的地方比复制十一份安全。</p>
 */
public final class ContainerSupport {

    private ContainerSupport() {
    }

    /**
     * 起一个容器，失败返回 {@code null}。
     *
     * @param factory     容器构造（镜像、端口、环境变量），此时还没 start
     * @param description 写进日志的描述，形如 {@code "Redis 容器(redis:7-alpine)"}
     */
    public static <T extends Startable> T tryStart(Supplier<T> factory, String description, Logger log) {
        return trySupply(() -> {
            T container = factory.get();
            container.start();
            return container;
        }, description, log);
    }

    /**
     * 执行一段可能失败的启动逻辑（多容器、需要先建网络的场景），失败返回 {@code null}。
     *
     * <p>与 {@link #tryStart} 的区别只在于"start 由调用方自己做"——RocketMQ 那种
     * "先建 Network 再起两个容器、最后拼成一个对象"的启动没法表达成单个 {@link Startable}。</p>
     */
    public static <T> T trySupply(Supplier<T> factory, String description, Logger log) {
        try {
            return factory.get();
        } catch (RuntimeException e) {
            log.error("{} 启动失败，测试将连接本地默认地址", description, e);
            return null;
        }
    }

    /**
     * 容器可用时用 {@code whenPresent} 算地址，否则用 {@code fallback}。
     *
     * <p>参数是泛型 token 而不是 {@code Container}：这个方法只关心"容器在不在"，
     * 把取值拿到调用方去写，URL 拼接、多值组合都能直接内联。</p>
     *
     * <p><b>调用方必须传 lambda 而不是方法引用</b>：{@code REDIS::getHost} 是绑定引用，
     * 在 {@code REDIS} 为 null 的那一刻就会 NPE，兜底逻辑根本来不及生效。</p>
     */
    public static <T> String valueOr(T container, Supplier<String> whenPresent, String fallback) {
        return container == null ? fallback : whenPresent.get();
    }

}