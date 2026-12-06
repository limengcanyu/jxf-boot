package org.asura.database;

import com.github.jasync.r2dbc.mysql.JasyncConnectionFactory;
import com.github.jasync.sql.db.Configuration;
import com.github.jasync.sql.db.mysql.pool.MySQLConnectionFactory;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

/**
 * 依赖外部 MySQL 实例（192.168.242.129:3306/artanis），默认禁用；
 * 改好地址后去掉 @Disabled 即可运行。
 */
@Disabled("需要本地 MySQL 实例")
class MySQLTests {

    @Test
    void mysql() {
        MySQLConnectionFactory mycf = new MySQLConnectionFactory(
                new Configuration("root", "192.168.242.129", 3306, "PassW0rd321", "artanis"));

        JasyncConnectionFactory cf = new JasyncConnectionFactory(mycf);

        DatabaseClient client = DatabaseClient.create(cf);

        client.sql("SELECT * FROM sys_user")
                .map((row, rowMetadata) -> row.get("name"))
                .all()
                .doOnNext(it -> System.out.println("Record: " + it))
                .blockFirst();
    }

}