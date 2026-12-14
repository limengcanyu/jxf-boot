package org.asura.fastexcel;

import cn.idev.excel.FastExcelFactory;
import cn.idev.excel.context.AnalysisContext;
import cn.idev.excel.event.AnalysisEventListener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 测试用的 xlsx 生成与读回。
 *
 * <p>不放 {@code src/test/resources} 下的二进制夹具：打开 diff 看不见改了什么，
 * 想加一列还要找工具重新生成。这里用 FastExcel 现场写、现场读，用例本身就是文档。
 */
public final class XlsxFixtures {

    private XlsxFixtures() {
    }

    /** 按给定的表头与数据行造一个 xlsx */
    public static byte[] build(List<String> head, List<List<Object>> rows) throws IOException {
        List<List<String>> headRows = new ArrayList<>();
        head.forEach(column -> headRows.add(List.of(column)));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FastExcelFactory.write(out)
                .sheet("Sheet1")
                .head(headRows)
                .doWrite(rows);
        return out.toByteArray();
    }

    /** 读出指定 sheet 的数据行（跳过第 1 行表头），key 是列索引 */
    public static List<Map<Integer, String>> read(byte[] xlsx, String sheetName) {
        return read(xlsx, sheetName, 1);
    }

    /** 读出指定 sheet 的所有行；{@code headRowNumber=0} 表示连表头一起读 */
    public static List<Map<Integer, String>> read(byte[] xlsx, String sheetName, int headRowNumber) {
        List<Map<Integer, String>> rows = new ArrayList<>();
        FastExcelFactory.read(new ByteArrayInputStream(xlsx), new AnalysisEventListener<Map<Integer, String>>() {
            @Override
            public void invoke(Map<Integer, String> data, AnalysisContext context) {
                rows.add(new LinkedHashMap<>(data));
            }

            @Override
            public void doAfterAllAnalysed(AnalysisContext context) {
                // 不需要额外处理
            }
        }).sheet(sheetName).headRowNumber(headRowNumber).doRead();
        return rows;
    }
}