package org.asura.fastexcel.dto;

import java.util.List;

/**
 * 一次导入的结果。
 *
 * <p>原来接口返回的是一段字符串：{@code "解析并校验成功！共读取2行有效数据：<整份 JSON>"}——
 * JSON 被塞在文本里，前端拿到还得再解析一遍，也顺手把整份数据打进了日志。
 *
 * @param fileName 上传的文件名
 * @param rowCount 解析出的有效数据行数
 * @param rows     逐行结果
 * @param <T>      固定列类型
 * @param <D>      动态列类型
 */
public record ImportResult<T, D>(String fileName, int rowCount, List<Row<T, D>> rows) {

    /**
     * 一行数据：Excel 里的行号 + 固定列 + 动态列。
     *
     * @param rowNum         Excel 里看到的行号（表头是第 1 行，第一条数据是第 2 行）
     * @param fixedColumn    固定列
     * @param dynamicColumns 动态列
     */
    public record Row<T, D>(int rowNum, T fixedColumn, List<D> dynamicColumns) {
    }
}