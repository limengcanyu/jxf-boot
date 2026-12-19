package org.asura.basic.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记一个方法需要记录操作审计。
 *
 * <p>两个改动：
 * <ul>
 *   <li>{@code type} 从 {@code int} 改成 {@link OperationalType}——原来要写
 *       {@code type = OperationalTypeConst.OPERATIONAL_TYPE_KEY_ADD}，写错数字只会得到空类型名；</li>
 *   <li>去掉 {@code @Inherited}。它只对类生效，标在方法上没有意义。</li>
 * </ul>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OperationalAudit {

    /** 方法名，用于日志；留空则由切面取方法签名 */
    String name() default "";

    /** 操作类型 */
    OperationalType type();
}