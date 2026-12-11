package org.asura.fastexcel.controller;

import cn.idev.excel.ExcelWriter;
import cn.idev.excel.FastExcelFactory;
import cn.idev.excel.converters.longconverter.LongStringConverter;
import cn.idev.excel.write.metadata.WriteSheet;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.asura.common.util.HttpUtils;
import org.asura.common.vo.DynamicFieldObjectRespVO;
import org.asura.fastexcel.sample.DynamicColumnSampleData;
import org.asura.fastexcel.sample.FixedColumnSampleData;
import org.asura.fastexcel.vo.FixedFieldObjectRespVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * 导出两个 sheet：sheet1 是动态列（列数随数据变），sheet2 是固定列。
 *
 * <p>整改前后三个问题：接口参数 {@code @Valid DynamicFieldObjectPageReqVO} 一次都没用到；
 * Content-Type 写的是 {@code application/vnd.ms-excel}（.xls 的老类型），但产出的是 xlsx；
 * Content-Disposition 只给百分号编码的 {@code filename=}，部分浏览器会显示成乱码文件名。
 */
@Slf4j
@RestController
@RequestMapping("/export")
public class ExportController {

    /** xlsx 的正式 MIME。写成 vnd.ms-excel 是 .xls 的，有些客户端会按老格式打开 */
    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @GetMapping("/export-excel")
    public void exportExcel(HttpServletResponse response) throws IOException {
        String fileName = "动态导出.xlsx";
        // filename 给老浏览器，filename* 给认 RFC 5987 的——中文文件名要两个都写才不会乱码
        response.setHeader("Content-Disposition",
                "attachment;filename=\"export.xlsx\";filename*=UTF-8''" + HttpUtils.encodeUtf8(fileName));
        response.setContentType(XLSX_CONTENT_TYPE);

        List<DynamicFieldObjectRespVO> rows = DynamicColumnSampleData.biwSysVehicleBomRows();
        List<String> dynamicFields = DynamicFieldObjectRespVO.getDynamicFieldList(rows);
        List<List<String>> head = DynamicFieldObjectRespVO.getHead(dynamicFields);
        List<List<Object>> data = DynamicFieldObjectRespVO.getData(dynamicFields, rows);

        try (ExcelWriter excelWriter = FastExcelFactory.write(response.getOutputStream())
                .autoCloseStream(false)
                .registerConverter(new LongStringConverter())
                .build()) {

            WriteSheet dynamicSheet = FastExcelFactory.writerSheet("sheet1")
                    .head(head)
                    .build();
            excelWriter.write(data, dynamicSheet);

            WriteSheet fixedSheet = FastExcelFactory.writerSheet("sheet2")
                    .head(FixedFieldObjectRespVO.class)
                    .build();
            excelWriter.write(FixedColumnSampleData.rows(), fixedSheet);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            // 响应流已经写了一部分的话，再改状态码也没用；记日志 + 抛出去让容器处理连接
            log.error("Excel 导出失败", e);
            throw e;
        }
    }
}