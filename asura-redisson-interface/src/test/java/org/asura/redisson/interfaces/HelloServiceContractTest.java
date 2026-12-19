package org.asura.redisson.interfaces;

import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 远程服务契约的形状约束。
 *
 * <p>这个模块没有实现、没有 Spring 上下文，能"坏"的方式全在形状上，而形状坏了**两端都会编译失败**——
 * 除非改的人同时把两端都改了，那就不失败了，改成"线上调用不通"。所以这里把形状钉住：</p>
 *
 * <ol>
 *   <li>只能是接口：Redisson 用 JDK 动态代理实现它，类不行；</li>
 *   <li>不能有 default / static 方法：它们由 JDK 在<b>客户端本地</b>执行，调用方会以为"调通了"，
 *       实际上一次网络都没走；</li>
 *   <li>方法签名固定：改参数名、换顺序都"能编译"，但会让旧客户端打到新服务端时参数全 null；</li>
 *   <li>不声明 checked 异常：远程异常是包在 {@code RemoteServiceException} 里的，声明了也传不回去，
 *       只会让调用方写一堆用不上的 catch；</li>
 *   <li>DTO 必须是 record 且字段类型在白名单内：塞进 JPA 实体是这类模块最常见的越界方式。</li>
 * </ol>
 */
class HelloServiceContractTest {

    /** codec 能可靠处理的基础类型。加新类型前先想一遍"codec 认不认"。 */
    private static final Set<Class<?>> CODEC_FRIENDLY_TYPES = Set.of(
            String.class, int.class, long.class, boolean.class, double.class,
            Integer.class, Long.class, Boolean.class, Double.class,
            Instant.class, LocalDate.class, LocalTime.class, LocalDateTime.class, BigDecimal.class);

    @Test
    @DisplayName("HelloService 必须是接口：Redisson 用 JDK 动态代理实现它")
    void isInterface() {
        assertThat(HelloService.class.isInterface()).isTrue();
        assertThat(Modifier.isAbstract(HelloService.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("不能有 default / static 方法：它们在客户端本地执行，看起来通了其实没走网络")
    void hasNoLocallyExecutedMethods() {
        List<String> offending = Arrays.stream(HelloService.class.getDeclaredMethods())
                .filter(m -> m.isDefault() || Modifier.isStatic(m.getModifiers()))
                .map(Method::getName)
                .toList();

        assertThat(offending)
                .as("这些方法会在客户端本地执行，远程调用根本不会发生")
                .isEmpty();
    }

    @Test
    @DisplayName("方法签名固定：hello(HelloRequest) → HelloReply、ping() → long")
    void methodSignaturesArePinned() throws Exception {
        Method hello = HelloService.class.getMethod("hello", HelloRequest.class);
        assertThat(hello.getReturnType()).isEqualTo(HelloReply.class);
        assertThat(Modifier.isAbstract(hello.getModifiers())).isTrue();

        Method ping = HelloService.class.getMethod("ping");
        assertThat(ping.getReturnType()).isEqualTo(long.class);
        // 小接口不为一次探测再定义 DTO：远程调用对基本类型最友好
        assertThat(ping.getParameterCount()).isZero();

        assertThat(HelloService.class.getDeclaredMethods()).hasSize(2);
    }

    @Test
    @DisplayName("不声明 checked 异常：远程异常包在 RemoteServiceException 里，声明了也用不上")
    void declaresNoCheckedExceptions() {
        for (Method method : HelloService.class.getDeclaredMethods()) {
            assertThat(method.getExceptionTypes())
                    .as("%s 声明了 checked 异常，调用方会以为 catch 得到，实际拿到的是 RemoteServiceException",
                            method.getName())
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("DTO 都是 record，且字段类型在 codec 能处理的范围内")
    void dtosAreRecordsWithCodecFriendlyTypes() {
        for (Class<?> dto : List.of(HelloRequest.class, HelloReply.class)) {
            assertThat(dto.isRecord()).as("%s 必须是 record（codec 靠它做无参构造/属性映射）", dto.getSimpleName())
                    .isTrue();
            for (RecordComponent component : dto.getRecordComponents()) {
                assertThat(CODEC_FRIENDLY_TYPES)
                        .as("%s.%s 的类型 %s 不在 codec 白名单里：远程调用只应该传 DTO 与基础类型，"
                                        + "不要塞 JPA/MyBatis 实体或服务端专属类型",
                                dto.getSimpleName(), component.getName(), component.getType().getSimpleName())
                        .contains(component.getType());
            }
        }
    }

    @Test
    @DisplayName("DTO 没有 setter：跨进程传的是快照，可变对象只会在两端各改各的")
    void dtosAreImmutable() {
        for (Class<?> dto : List.of(HelloRequest.class, HelloReply.class)) {
            List<String> setters = Arrays.stream(dto.getDeclaredMethods())
                    .filter(m -> m.getName().startsWith("set"))
                    .map(Method::getName)
                    .collect(Collectors.toList());
            assertThat(setters).as("%s 出现了 setter", dto.getSimpleName()).isEmpty();
        }
    }

}