package org.asura.schedule;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 定时任务示例：Quartz + JDBC JobStore，演示持久化、并发禁止、失败重试与动态管理。
 * <p>
 * 端口 8102，数据源是真实 MySQL（QRTZ_* 表真实存在，用来证明不是 RAMJobStore）。
 */
@SpringBootApplication
public class AsuraScheduleApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraScheduleApplication.class, args);
    }
}