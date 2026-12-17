package org.asura.redisson.lock;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明式分布式锁：包住整个方法，进入前加锁、退出时（含异常）释放。
 *
 * <pre>
 * &#64;DistributedLock(key = "'order:pay:' + #orderId")
 * public void pay(String orderId) { ... }
 * </pre>
 *
 * <p>key 是 SpEL 表达式，可以使用方法参数名（需要编译保留参数名，Spring Boot 默认已开启）。</p>
 *
 * <p><b>只能标在方法上。</b>原来 {@code @Target} 里还写了 {@code TYPE}，但切面的切点是
 * {@code @annotation(...)}（只匹配方法级），标在类上不会报错、也不会加锁——这类"注了等于没注"的问题
 * 在压测里才看得出来。要么用方法注解，要么在类里每个方法上重复标一次。</p>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DistributedLock {

    /**
     * SpEL 表达式，为空时默认 {@code 类名#方法名}——只适合"全局串行"的场景，
     * 否则不同业务参数会被同一把锁挡住。
     */
    String key() default "";

    /** 获取锁的最长等待秒数。 */
    long waitTimeSeconds() default 3;

    /** 租期秒数；-1 表示看门狗自动续期。 */
    long leaseTimeSeconds() default -1;
}