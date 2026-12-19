package org.asura.fastexcel.controller;

import org.asura.fastexcel.dto.ImportResult;
import org.asura.fastexcel.service.ExcelImportService;
import org.asura.fastexcel.validator.GenericExcelDataValidator;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.asura.fastexcel.vo.OrderExcelDynamicColumnVO;
import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 上传前的挡板必须挡在解析器之前：空文件、无文件名、非 Excel 都在这里拒掉，
 * 否则一个改名成 .xlsx 的 500MB 文件会先进 FastExcel 再报错。
 */
@DisplayName("ExcelUploadController：上传前置校验与结果映射")
class ExcelUploadControllerTest {

    private final ExcelImportService importService = mock(ExcelImportService.class);

    private final GenericExcelDataValidator validator = mock(GenericExcelDataValidator.class);

    private final ExcelUploadController controller = new ExcelUploadController(importService, validator);

    private static MockMultipartFile file(String originalFilename) {
        return new MockMultipartFile("file", originalFilename,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[]{1, 2, 3});
    }

    private static ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> dynamicRow(int rowNum, String project) {
        ExcelFixedColumnVO fixed = new ExcelFixedColumnVO();
        fixed.setProject(project);
        ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> row = new ExcelDataVO<>();
        row.setFixedColumn(fixed);
        row.setDynamicColumns(new ArrayList<>());
        row.setRowNum(rowNum);
        return row;
    }

    @Test
    @DisplayName("通用模板：解析结果按行映射成 DTO，校验器被真正调用")
    void uploadsDynamicTemplate() throws IOException {
        MockMultipartFile file = file("demo.xlsx");
        when(importService.importDynamic(file)).thenReturn(List.of(dynamicRow(2, "project001")));

        ImportResult<ExcelFixedColumnVO, ExcelDynamicColumnVO> result = controller.uploadAndParseExcel(file);

        assertThat(result.fileName()).isEqualTo("demo.xlsx");
        assertThat(result.rowCount()).isEqualTo(1);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.rowNum()).isEqualTo(2);
            assertThat(row.fixedColumn().getProject()).isEqualTo("project001");
            assertThat(row.dynamicColumns()).isEmpty();
        });
        verify(validator).validateAndThrow(anyList());
    }

    @Test
    @DisplayName("BOM 模板：同样映射，文件名取原始名")
    void uploadsBomTemplate() throws IOException {
        MockMultipartFile file = file("bom.xlsx");
        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> rows = new ArrayList<>();
        ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> row = new ExcelDataVO<>();
        row.setFixedColumn(new OrderExcelFixedColumnVO());
        row.setDynamicColumns(List.of());
        row.setRowNum(2);
        rows.add(row);
        when(importService.importBom(file)).thenReturn(rows);

        ImportResult<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> result = controller
                .uploadFullConfigBom(file);

        assertThat(result.fileName()).isEqualTo("bom.xlsx");
        assertThat(result.rowCount()).isEqualTo(1);
        verify(validator).validateAndThrow(anyList());
    }

    @Test
    @DisplayName("空文件 / null 文件在解析前就被拒")
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> controller.uploadAndParseExcel(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上传的文件不能为空");
        assertThatThrownBy(() -> controller.uploadFullConfigBom(
                new MockMultipartFile("file", "empty.xlsx", "text/plain", new byte[0])))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上传的文件不能为空");

        verifyNoInteractions(importService, validator);
    }

    @Test
    @DisplayName("没有文件名直接拒（拿不到文件名就没法回显给用户）")
    void rejectsMissingFileName() {
        MultipartFile nameless = mock(MultipartFile.class);
        when(nameless.isEmpty()).thenReturn(false);
        when(nameless.getOriginalFilename()).thenReturn(null);

        assertThatThrownBy(() -> controller.uploadAndParseExcel(nameless))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("没有文件名");
    }

    @Test
    @DisplayName("非 Excel 后缀拒绝，消息里带上收到的文件名")
    void rejectsNonExcelExtension() {
        assertThatThrownBy(() -> controller.uploadAndParseExcel(file("data.csv")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("仅支持 Excel 文件").hasMessageContaining("data.csv");
    }

    @Test
    @DisplayName("后缀大小写不敏感，.XLSX 也是合法输入")
    void acceptsUpperCaseExtension() throws IOException {
        MockMultipartFile file = file("DEMO.XLSX");
        when(importService.importDynamic(file)).thenReturn(List.of());

        assertThat(controller.uploadAndParseExcel(file).rowCount()).isZero();
    }

    @Test
    @DisplayName("老的 .xls 后缀也放行，只有两个后缀都不匹配才拒")
    void acceptsLegacyXlsExtension() throws IOException {
        MockMultipartFile file = file("legacy.XLS");

        controller.uploadAndParseExcel(file);

        verify(importService).importDynamic(file);
    }

    @Test
    @DisplayName("解析阶段的 IOException 不吞，交给全局异常处理")
    void propagatesIoException() throws IOException {
        MockMultipartFile file = file("demo.xlsx");
        when(importService.importDynamic(any(MultipartFile.class))).thenThrow(new IOException("read error"));

        assertThatThrownBy(() -> controller.uploadAndParseExcel(file))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("read error");
    }

}