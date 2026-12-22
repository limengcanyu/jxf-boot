package org.asura.mybatisplus.druid.multi.datasource.datasource;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 逐库执行建表脚本。
 *
 * <p>{@code spring.sql.init} 只作用于主数据源，多数据源必须自己遍历初始化，
 * 否则只有默认库有表。
 *
 * <p><b>默认不清库。</b>脚本本身是幂等的（{@code CREATE TABLE IF NOT EXISTS} + {@code INSERT IGNORE}），
 * 所以已有数据会原样保留。只有显式打开 {@code asura.datasource.reset-on-startup=true} 时，
 * 才会按 {@link Database#tables()} 先 DROP 再建——这个开关只给集成测试和本地演示用：
 * 改前脚本里写死 {@code DROP TABLE IF EXISTS}，每次重启都把三个库清空，实测下单后重启，
 * 订单和用户的下单计数一起消失，而日志里只有一句"初始化完成"。
 */
@Component
public class DataSourceInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSourceInitializer.class);

    private final DataSource userDataSource;

    private final DataSource companyDataSource;

    private final DataSource orderDataSource;

    private final boolean resetOnStartup;

    /** 只建表、不清库，给单测和"生产只补建表"的调用方用。 */
    public DataSourceInitializer(DataSource userDataSource,
                                 DataSource companyDataSource,
                                 DataSource orderDataSource) {
        this(userDataSource, companyDataSource, orderDataSource, false);
    }

    @Autowired
    public DataSourceInitializer(@Qualifier("userDataSource") DataSource userDataSource,
                                 @Qualifier("companyDataSource") DataSource companyDataSource,
                                 @Qualifier("orderDataSource") DataSource orderDataSource,
                                 @Value("${asura.datasource.reset-on-startup:false}") boolean resetOnStartup) {
        this.userDataSource = userDataSource;
        this.companyDataSource = companyDataSource;
        this.orderDataSource = orderDataSource;
        this.resetOnStartup = resetOnStartup;
    }

    @Override
    public void run(ApplicationArguments args) {
        initialize(Database.USER, userDataSource);
        initialize(Database.COMPANY, companyDataSource);
        initialize(Database.ORDER, orderDataSource);
    }

    private void initialize(Database database, DataSource dataSource) {
        if (resetOnStartup) {
            dropTables(database, dataSource);
        }
        ResourceDatabasePopulator populator =
                new ResourceDatabasePopulator(new ClassPathResource("db/" + database.key() + ".sql"));
        populator.execute(dataSource);
        log.info("初始化{}完成：db/{}.sql（resetOnStartup={}）", database.label(), database.key(), resetOnStartup);
    }

    /** 只被 {@code asura.datasource.reset-on-startup=true} 触发：把本库托管的表清掉再建。 */
    private void dropTables(Database database, DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            for (String table : database.tables()) {
                statement.execute("drop table if exists " + table);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("重置" + database.label() + "失败", e);
        }
    }
}
