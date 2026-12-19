package org.asura.resilience4j;

import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.asura.resilience4j.exception.BusinessException;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * resilience4j 配置契约的集成测试。
 *
 * <p>原来的 {@code AsuraResilience4JApplicationTests} 只有空 {@code contextLoads}：
 * 上下文能起来就算过，配置文件里阈值写错、实例名拼错、`baseConfig` 引用不存在的配置，全都测不出来。
 * 这里逐项断言"配置真的生效了"——实例存在，且关键阈值与 YAML 一致。
 */
@SpringBootTest(properties = "spring.profiles.active=resilience4j")
class Resilience4jConfigIT {

    @Autowired
    private RateLimiterRegistry rateLimiterRegistry;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private BulkheadRegistry bulkheadRegistry;

    @Autowired
    private RetryRegistry retryRegistry;

    @Autowired
    private TimeLimiterRegistry timeLimiterRegistry;

    @Test
    void rateLimiterInstancesMatchConfiguration() {
        var backendA = rateLimiterRegistry.rateLimiter("backendA");
        assertEquals(3, backendA.getRateLimiterConfig().getLimitForPeriod(), "backendA 继承 default 的 3 次/秒");
        assertEquals(0, backendA.getRateLimiterConfig().getTimeoutDuration().toMillis(), "default 的超时等待为 0");

        var backendB = rateLimiterRegistry.rateLimiter("backendB");
        assertEquals(1, backendB.getRateLimiterConfig().getLimitForPeriod());
        assertEquals(10_000, backendB.getRateLimiterConfig().getLimitRefreshPeriod().toMillis());
        assertEquals(3_000, backendB.getRateLimiterConfig().getTimeoutDuration().toMillis());
    }

    @Test
    void circuitBreakerUsesCustomFailurePredicate() {
        var config = circuitBreakerRegistry.circuitBreaker("backendB").getCircuitBreakerConfig();
        assertEquals(60f, config.getFailureRateThreshold());
        assertEquals(5, config.getMinimumNumberOfCalls());
        assertEquals(5_000L, config.getWaitIntervalFunctionInOpenState().apply(1));
        // YAML 里配的是自定义 RecordFailurePredicate：除 BusinessException 之外都算失败
        assertTrue(config.getRecordExceptionPredicate().test(new java.io.IOException("boom")),
                "IO 异常应被记为失败");
        assertFalse(config.getRecordExceptionPredicate().test(new BusinessException("业务拒绝")),
                "BusinessException 不应被记为失败");
    }

    @Test
    void slidingWindowIsTimeBasedWithThreeSeconds() {
        var config = circuitBreakerRegistry.circuitBreaker("backendB").getCircuitBreakerConfig();
        assertEquals(CircuitBreakerConfig.SlidingWindowType.TIME_BASED, config.getSlidingWindowType());
        assertEquals(3, config.getSlidingWindowSize());
        assertEquals(1, config.getPermittedNumberOfCallsInHalfOpenState());
    }

    @Test
    void bulkheadAndRetryInstancesAreRegistered() {
        assertEquals(3, bulkheadRegistry.bulkhead("bulkheadA").getBulkheadConfig().getMaxConcurrentCalls());
        assertEquals(10, bulkheadRegistry.bulkhead("bulkheadA").getBulkheadConfig().getMaxWaitDuration().toMillis());

        var backendA = retryRegistry.retry("backendA");
        assertEquals(3, backendA.getRetryConfig().getMaxAttempts());
        // resilience4j 2.x 用 waitDuration 配置时填的是 IntervalBiFunction，getIntervalFunction() 为 null
        assertEquals(3_000L, backendA.getRetryConfig().getIntervalBiFunction().apply(1, null));
    }

    @Test
    void timeLimiterIsRegisteredAndRejectsNothingAtStartup() {
        var backendA = timeLimiterRegistry.timeLimiter("backendA");
        assertEquals(2_000, backendA.getTimeLimiterConfig().getTimeoutDuration().toMillis());
        assertTrue(timeLimiterRegistry.getAllTimeLimiters().size() >= 2, "backendA/backendB 都应注册");
    }
}
