package org.asura.guava;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 切面行为：有令牌正常放行，没令牌抛限流异常，key 缺省时按方法生成。
 */
class GuavaLimiterAopTest {

    private final GuavaRateLimiterRegistry registry = new GuavaRateLimiterRegistry();
    private final GuavaLimiterAop aop = new GuavaLimiterAop(registry);

    static class Sample {

        @GuavaLimiter(key = "aop-sample", permitsPerSecond = 1, timeout = 0, msg = "太快了，请稍后再试")
        public String handle() {
            return "ok";
        }

        @GuavaLimiter(permitsPerSecond = 1, timeout = 0)
        public String withoutKey() {
            return "ok";
        }

        /** 没有 @GuavaLimiter：切面必须原样放行，且不能凭空建桶。 */
        public String plain() {
            return "plain";
        }
    }

    @Test
    @DisplayName("有令牌时正常执行业务方法")
    void proceedsWhenPermitAvailable() throws Throwable {
        assertThat(aop.around(pointcutFor("handle"))).isEqualTo("ok");
    }

    @Test
    @DisplayName("令牌耗尽时抛 RateLimitExceededException，消息取注解里的 msg")
    void rejectsWhenExhausted() throws Throwable {
        aop.around(pointcutFor("handle"));

        assertThatThrownBy(() -> aop.around(pointcutFor("handle")))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("太快了，请稍后再试");
    }

    @Test
    @DisplayName("注解不写 key 时按 类名#方法名 兜底，不同方法不共用桶")
    void fallsBackToMethodKeyWhenKeyBlank() throws Throwable {
        aop.around(pointcutFor("withoutKey"));
        assertThat(registry.size()).as("缺省 key 也会建桶").isEqualTo(1);

        aop.around(pointcutFor("handle"));
        assertThat(registry.size()).as("显式 key 与缺省 key 各自成桶").isEqualTo(2);
    }

    @Test
    @DisplayName("方法上没有注解时直接放行，不建桶")
    void bypassesMethodsWithoutAnnotation() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(Sample.class.getMethod("plain"));
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.proceed()).thenReturn("plain");

        assertThat(aop.around(joinPoint)).isEqualTo("plain");
        assertThat(registry.size()).as("无注解不该产生令牌桶").isZero();
    }

    private ProceedingJoinPoint pointcutFor(String methodName) throws Throwable {
        Method method = Sample.class.getMethod(methodName);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.proceed()).thenReturn("ok");
        return joinPoint;
    }
}
