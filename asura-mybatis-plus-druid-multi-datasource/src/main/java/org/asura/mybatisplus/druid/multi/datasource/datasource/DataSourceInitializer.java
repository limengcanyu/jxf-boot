package org.asura.mybatisplus.druid.multi.datasource.datasource;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

/**
 * 逐库执行建表脚本。
 *
 * <p>{@code spring.sql.init} 只作用于主数据源，多数据源必须自己遍历初始化，
 * 否则只有默认库有表。
 */
@Component
public class DataSourceInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSourceInitializer.class);

    private final DataSource userDataSource;

    private final DataSource companyDataSource;

    private final DataSource orderDataSource;

    public DataSourceInitializer(@Qualifier("userDataSource") DataSource userDataSource,
                                 @Qualifier("companyDataSource") DataSource companyDataSource,
                                 @Qualifier("orderDataSource") DataSource orderDataSource) {
        this.userDataSource = userDataSource;
        this.companyDataSource = companyDataSource;
        this.orderDataSource = orderDataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        initialize(Database.USER, userDataSource);
        initialize(Database.COMPANY, companyDataSource);
        initialize(Database.ORDER, orderDataSource);
    }

    private void initialize(Database database, DataSource dataSource) {
        ResourceDatabasePopulator populator =
                new ResourceDatabasePopulator(new ClassPathResource("db/" + database.key() + ".sql"));
        populator.execute(dataSource);
        log.info("初始化{}完成：db/{}.sql", database.label(), database.key());
    }
}
