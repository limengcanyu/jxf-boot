package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 枚举 key 同时是配置前缀，改名会静默把数据源指到不存在的配置上，所以钉死。
 */
class DatabaseTest {

    @Test
    @DisplayName("三个库的 key 与 application.yaml 的 asura.datasource.* 对齐")
    void keysMatchConfigurationPrefix() {
        assertThat(Database.USER.key()).isEqualTo("user");
        assertThat(Database.COMPANY.key()).isEqualTo("company");
        assertThat(Database.ORDER.key()).isEqualTo("order");
    }

    @Test
    @DisplayName("label 只用于日志，但也不能为空")
    void labelsArePresent() {
        assertThat(Database.USER.label()).isEqualTo("用户库");
        assertThat(Database.COMPANY.label()).isEqualTo("公司库");
        assertThat(Database.ORDER.label()).isEqualTo("订单库");
    }

}