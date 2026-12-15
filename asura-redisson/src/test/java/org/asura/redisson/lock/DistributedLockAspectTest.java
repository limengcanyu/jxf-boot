package org.asura.redisson.lock;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 切面单元测试：不连 Redis，只验证"key 解析 + 加锁/解锁时机"。
 */
class DistributedLockAspectTest {

    private final DistributedLockService lockService = mock(DistributedLockService.class);
    private final DistributedLockAspect aspect = new DistributedLockAspect(lockService);

    @Test
    @DisplayName("SpEL 用方法参数拼 key，成功后释放锁")
    void shouldResolveKeyAndUnlock() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1001"});
        DistributedLock annotation = annotation("'demo:pay:' + #orderId", 2, 5);
        when(lockService.tryLock(anyString(), any(), any())).thenReturn(true);
        when(joinPoint.proceed()).thenReturn("ok");

        Object result = aspect.around(joinPoint, annotation);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(lockService).tryLock(keyCaptor.capture(), eq(Duration.ofSeconds(2)), eq(Duration.ofSeconds(5)));
        assertThat(keyCaptor.getValue()).isEqualTo("demo:pay:O-1001");
        verify(lockService).unlock("demo:pay:O-1001");
        assertThat(result).isEqualTo("ok");
    }

    @Test
    @DisplayName("拿不到锁直接失败，不执行方法也不解锁")
    void shouldFailFastWhenLockNotAcquired() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1002"});
        DistributedLock annotation = annotation("'demo:pay:' + #orderId", 1, -1);
        when(lockService.tryLock(anyString(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> aspect.around(joinPoint, annotation))
                .isInstanceOf(LockAcquisitionException.class)
                .hasMessageContaining("demo:pay:O-1002");

        verify(joinPoint, never()).proceed();
        verify(lockService, never()).unlock(anyString());
    }

    @Test
    @DisplayName("方法抛异常时也要释放锁")
    void shouldUnlockWhenMethodFails() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1003"});
        DistributedLock annotation = annotation("'demo:pay:' + #orderId", 1, 1);
        when(lockService.tryLock(anyString(), any(), any())).thenReturn(true);
        when(joinPoint.proceed()).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> aspect.around(joinPoint, annotation))
                .isInstanceOf(IllegalStateException.class);

        verify(lockService).unlock("demo:pay:O-1003");
    }

    @Test
    @DisplayName("key 为空时退化为 类名#方法名")
    void shouldFallbackToMethodName() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1004"});
        DistributedLock annotation = annotation("", 1, 1);
        when(lockService.tryLock(anyString(), any(), any())).thenReturn(true);

        aspect.around(joinPoint, annotation);

        verify(lockService).tryLock(eq("DemoTarget#pay"), any(), any());
    }

    @Test
    @DisplayName("表达式解析出 null/空白 key 时立刻失败，不能拿空 key 去抢锁")
    void shouldRejectResolvedBlankKey() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{null});
        DistributedLock annotation = annotation("#orderId", 1, 1);

        assertThatThrownBy(() -> aspect.around(joinPoint, annotation))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("key 为空");

        verify(lockService, never()).tryLock(anyString(), any(), any());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("key 为 null（与空串等价）同样退化为 类名#方法名，不 NPE")
    void shouldFallbackWhenKeyIsNull() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1005"});
        DistributedLock annotation = annotation(null, 1, 1);
        when(lockService.tryLock(anyString(), any(), any())).thenReturn(true);

        aspect.around(joinPoint, annotation);

        verify(lockService).tryLock(eq("DemoTarget#pay"), any(), any());
    }

    @Test
    @DisplayName("表达式解析出空白字符串（非 null）也要拒绝")
    void shouldRejectResolvedEmptyString() throws Throwable {
        ProceedingJoinPoint joinPoint = joinPoint("pay", new Class<?>[]{String.class}, new Object[]{"O-1006"});
        DistributedLock annotation = annotation("''", 1, 1);

        assertThatThrownBy(() -> aspect.around(joinPoint, annotation))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("key 为空");

        verify(lockService, never()).tryLock(anyString(), any(), any());
    }

    private ProceedingJoinPoint joinPoint(String methodName, Class<?>[] parameterTypes, Object[] args) throws Exception {
        Method method = DemoTarget.class.getMethod(methodName, parameterTypes);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);
        when(signature.getDeclaringType()).thenReturn(DemoTarget.class);
        when(signature.getName()).thenReturn(methodName);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getArgs()).thenReturn(args);
        return joinPoint;
    }

    private DistributedLock annotation(String key, long waitSeconds, long leaseSeconds) {
        DistributedLock annotation = mock(DistributedLock.class);
        when(annotation.key()).thenReturn(key);
        when(annotation.waitTimeSeconds()).thenReturn(waitSeconds);
        when(annotation.leaseTimeSeconds()).thenReturn(leaseSeconds);
        return annotation;
    }

    @SuppressWarnings("unused")
    static class DemoTarget {
        public String pay(String orderId) {
            return "paid " + orderId;
        }

        public Map<String, Object> other(String id) {
            return Map.of("id", id);
        }
    }
}