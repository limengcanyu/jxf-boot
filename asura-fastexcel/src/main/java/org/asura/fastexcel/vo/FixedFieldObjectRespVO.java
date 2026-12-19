package org.asura.fastexcel.vo;

import cn.idev.excel.annotation.ExcelIgnoreUnannotated;
import cn.idev.excel.annotation.ExcelProperty;
import lombok.Data;

/**
 * 固定列导出的行。示例数据在 {@code sample/FixedColumnSampleData}。
 */
@ExcelIgnoreUnannotated
@Data
public class FixedFieldObjectRespVO {

    @ExcelProperty(value = "项目")
    private String project;

    @ExcelProperty(value = "阶段")
    private String stage;

    @ExcelProperty(value = "标识")
    private String identifier;
}
