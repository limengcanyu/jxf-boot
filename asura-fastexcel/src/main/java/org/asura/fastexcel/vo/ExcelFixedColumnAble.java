package org.asura.fastexcel.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Map;

/**
 * 固定列的"列名 ↔ 索引名 ↔ 属性名"映射由 VO 自己声明。
 *
 * <p>这四个方法只是给解析器看的元数据，不是数据。它们符合 getter 命名，
 * Jackson 会把它们当成属性一起序列化，接口响应里就会平白多出四坨映射表——
 * 所以统一标 {@link JsonIgnore}。
 */
public interface ExcelFixedColumnAble {

    @JsonIgnore
    Map<String, String> getHeadToIndexName();

    @JsonIgnore
    Map<String, Integer> getIndexNameToIndexValue();

    @JsonIgnore
    Map<String, String> getIndexNameToHead();

    @JsonIgnore
    Map<String, String> getFieldNameToIndexName();

}
