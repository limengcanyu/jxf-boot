package org.asura.redisson.lock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 注解使用范围的契约测试。
 *
 * <p>{@code @DistributedLock} 靠切面的 {@code @annotation(...)} 切点生效，而这个切点只匹配方法级。
 * 之前 {@code @Target} 里写着 {@code TYPE}，于是标在类上既不报错也不加锁，
 * 只有在压测发现"锁完全没起作用"时才会查到。把 {@code TYPE} 去掉之后，标错位置变成编译期错误。
 */
class DistributedLockContractTest {

    @Test
    @DisplayName("@DistributedLock 只能标在方法上，类级注解不能出现在注解声明里")
    void targetIsMethodOnly() {
        Target target = DistributedLock.class.getAnnotation(Target.class);

        assertThat(target).isNotNull();
        assertThat(target.value()).containsExactly(ElementType.METHOD);
    }
}