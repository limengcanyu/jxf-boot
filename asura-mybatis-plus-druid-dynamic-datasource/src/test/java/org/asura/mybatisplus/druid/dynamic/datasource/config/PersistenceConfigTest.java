package org.asura.mybatisplus.druid.dynamic.datasource.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;

import static org.assertj.core.api.Assertions.assertThat;

class PersistenceConfigTest {

    @Test
    @DisplayName("Mapper 扫描包与仓储实际包名一致")
    void scansMapperPackage() {
        MapperScan scan = PersistenceConfig.class.getAnnotation(MapperScan.class);

        assertThat(scan).isNotNull();
        assertThat(scan.value()[0])
                .isEqualTo("org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.mapper");
        assertThat(new PersistenceConfig()).isNotNull();
    }
}
