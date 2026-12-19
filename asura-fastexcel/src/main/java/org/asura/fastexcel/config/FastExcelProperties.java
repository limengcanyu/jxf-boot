package org.asura.fastexcel.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 导入导出的边界参数。
 *
 * @param maxRows     单次导入允许的最大数据行，超过直接拒绝（SAX 流式读也还是会把结果攒在内存里）
 * @param maxErrorRows 校验失败时最多回显多少行的错误，避免一份错表回几千行提示
 */
@ConfigurationProperties("asura.fastexcel")
public record FastExcelProperties(
        @DefaultValue("50000") int maxRows,
        @DefaultValue("20") int maxErrorRows) {

    public FastExcelProperties {
        if (maxRows <= 0) {
            maxRows = 50000;
        }
        if (maxErrorRows <= 0) {
            maxErrorRows = 20;
        }
    }
}