package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记方法在哪个库上执行。
 *
 * <p>必须标在<b>事务边界外层</b>的公开方法上（Controller 调用的那个 service 方法），
 * 由 {@link DataSourceAspect} 在方法进入前切换数据源。标在 Mapper 或事务内层方法上是无效的，
 * 原因见 README 的“事务内切库为什么无效”。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface UseDataSource {

    Database value();
}
