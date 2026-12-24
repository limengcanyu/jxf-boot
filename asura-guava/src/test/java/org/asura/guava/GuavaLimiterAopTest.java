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

        /** 第二个不写 key 的方法：用来验证"缺省 key 按方法名区分"。 */
        @GuavaLimiter(permitsPerSecond = 1, timeout = 0)
        public String withoutKeyAnother() {
            return "ok";
        }

        /** 与 {@link #sharedB()} 共用同一个显式 key，令牌要互相抢。 */
        @GuavaLimiter(key = "aop-shared", permitsPerSecond = 1, timeout = 0)
        public String sharedA() {
            return "ok";
        }

        @GuavaLimiter(key = "aop-shared", permitsPerSecond = 1, timeout = 0)
        public String sharedB() {
            return "ok";
        }

        /** 没有 @GuavaLimiter：切面必须原样放行，且不能凭空建桶。 */
        public String plain() {
            return "plain";
        }

        /** 每两秒一个令牌，用来验证 Retry-After 不是恒等于 1。 */
        @GuavaLimiter(key = "aop-slow", permitsPerSecond = 0.5, timeout = 0, msg = "太慢了")
        public String slow() {
            return "ok";
        }
    }

    /** 接口方法本身没有注解，注解在实现类上——JDK 动态代理的典型形态。 */
    interface LimitApi {
        String call();
    }

    static class LimitApiImpl implements LimitApi {

        @Override
        @GuavaLimiter(key = "aop-interface", permitsPerSecond = 1, timeout = 0, msg = "接口方法限流")
        public String call() {
            return "ok";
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
    @DisplayName("两个都没写 key 的方法各自成桶：退化成同一个空串桶时，A 用完 B 就被误限")
    void blankKeysGetDistinctBucketsPerMethod() throws Throwable {
        aop.around(pointcutFor("withoutKey"));

        assertThat(aop.around(pointcutFor("withoutKeyAnother")))
                .as("另一个不写 key 的方法不该被前一个抢走令牌")
                .isEqualTo("ok");
    }

    @Test
    @DisplayName("显式写同一个 key 的两个方法共用一个桶：key 没生效时它们会各自放行")
    void explicitKeysAreSharedAcrossMethods() throws Throwable {
        aop.around(pointcutFor("sharedA"));

        assertThatThrownBy(() -> aop.around(pointcutFor("sharedB")))
                .as("同一个 key 的桶已经空了，第二个方法必须被拒")
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    @DisplayName("JDK 代理拿到的是接口方法时，注解照样能从实现类上找到")
    void resolvesAnnotationFromTargetClassUnderJdkProxy() throws Throwable {
        // 注解写在实现类方法上；切面通过接口签名进来（JDK 动态代理的形态）
        Method apiMethod = LimitApi.class.getMethod("call");
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(apiMethod);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new LimitApiImpl());
        when(joinPoint.proceed()).thenReturn("ok");

        aop.around(joinPoint);

        assertThatThrownBy(() -> aop.around(joinPoint))
                .as("只认接口方法的话这里会静默放行，限流等于没配")
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("接口方法限流");
    }

    @Test
    @DisplayName("拒绝时给出的 Retry-After 与速率对得上")
    void reportsRetryAfterMatchingTheRate() throws Throwable {
        ProceedingJoinPoint joinPoint = pointcutFor("slow");
        aop.around(joinPoint);

        assertThatThrownBy(() -> aop.around(joinPoint))
                .isInstanceOfSatisfying(RateLimitExceededException.class,
                        error -> assertThat(error.getRetryAfterSeconds())
                                .as("0.5 个/秒，两秒才攒出一个令牌")
                                .isEqualTo(2L));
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
