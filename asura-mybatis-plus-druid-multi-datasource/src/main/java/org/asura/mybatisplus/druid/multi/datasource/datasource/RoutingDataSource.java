package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

/**
 * 按 {@link DataSourceContext} 里的当前库选连接。
 *
 * <p>注意它是 {@code AbstractRoutingDataSource}：{@code getConnection()} 返回的就是
 * 目标库的连接，一旦连接被 Spring 的事务同步器绑定到线程上，后续再切库也不会换连接。
 */
public class RoutingDataSource extends AbstractRoutingDataSource {

    @Override
    protected Object determineCurrentLookupKey() {
        return DataSourceContext.current();
    }
}
