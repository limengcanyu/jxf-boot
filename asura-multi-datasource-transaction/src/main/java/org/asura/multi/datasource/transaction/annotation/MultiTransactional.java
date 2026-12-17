package org.asura.multi.datasource.transaction.annotation;


import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 多数据源事务注解。
 *
 * <p>{@code transactionManager} 写要一起开事务的管理器 bean 名，顺序即开启顺序；
 * 提交/回滚按逆序。留空表示"不开启任何事务"，方法直接执行。</p>
 *
 * <p>没有 {@code @Inherited}：它只对类继承生效，标在方法注解上完全是摆设。
 * 也正因为切点是 {@code @annotation}，这个注解只能标在方法上——标在类上不会生效。</p>
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface MultiTransactional {

    String[] transactionManager() default {};

}
