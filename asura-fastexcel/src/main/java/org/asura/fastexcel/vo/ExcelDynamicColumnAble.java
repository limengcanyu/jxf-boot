package org.asura.fastexcel.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Map;

/**
 * 动态列的两组字段映射，同 {@link ExcelFixedColumnAble}：是元数据，不是数据。
 */
public interface ExcelDynamicColumnAble {

    @JsonIgnore
    Map<String, String> getFixedColumnFieldNameToIndexName();

    @JsonIgnore
    Map<String, String> getDynamicColumnFieldName();

}
