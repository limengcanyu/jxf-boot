package org.asura.fastexcel.service;

import org.asura.fastexcel.XlsxFixtures;
import org.asura.fastexcel.config.FastExcelProperties;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 读法收拢在一处之后，只需要在这里证明三件事：读第一个 sheet、表头算第 1 行、
 * 两个模板都能把宽表拆成"固定列 + 动态列明细"。
 */
@DisplayName("ExcelImportService：xlsx → VO")
class ExcelImportServiceTest {

    private final ExcelImportService service = new ExcelImportService(new FastExcelProperties(50000, 20));

    private static MockMultipartFile xlsx(String fileName, List<String> head, List<List<Object>> rows)
            throws IOException {
        return new MockMultipartFile("file", fileName,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                XlsxFixtures.build(head, rows));
    }

    @Test
    @DisplayName("通用模板：固定列 + 动态列拆开，动态列共用固定列的项目/阶段")
    void importsDynamicTemplate() throws IOException {
        MockMultipartFile file = xlsx("demo.xlsx", List.of("项目", "阶段", "标识", "备注", "biw001", "biw002"),
                List.of(
                        List.of("project001", "stage001", "bli001", "r1", 1, 2),
                        List.of("project002", "stage002", "bli002", "r2", 3, "")));

        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = service.importDynamic(file);

        assertThat(rows).hasSize(2);
        ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> first = rows.get(0);
        assertThat(first.getRowNum()).isEqualTo(2);
        assertThat(first.getFixedColumn().getProject()).isEqualTo("project001");
        assertThat(first.getDynamicColumns()).extracting(ExcelDynamicColumnVO::getColumnName)
                .containsExactly("biw001", "biw002");
        assertThat(rows.get(1).getDynamicColumns()).as("空单元格不生成明细").hasSize(1);
        assertThat(rows.get(1).getDynamicColumns().get(0).getColumnValue()).isEqualTo("3");
    }

    @Test
    @DisplayName("BOM 模板：9 个固定列按类型转换，样车列展开成明细")
    void importsBomTemplate() throws IOException {
        MockMultipartFile file = xlsx("bom.xlsx", List.of("序号", "PSS", "FG", "POS", "层级", "零件号",
                        "零件英文名称", "零件中文名称", "用量", "样车001"),
                List.of(List.of(5, "050", "2600", "020", 1, "6608107027", "EXPANSION TANK ASSY",
                        "膨胀水壶总成", 2, "Y")));

        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> rows = service.importBom(file);

        assertThat(rows).hasSize(1);
        OrderExcelFixedColumnVO fixed = rows.get(0).getFixedColumn();
        assertThat(fixed.getSerialNumber()).isEqualTo(5L);
        assertThat(fixed.getLevel()).isEqualTo(1);
        assertThat(fixed.getUsageQuantity()).isEqualTo(2);
        assertThat(rows.get(0).getDynamicColumns()).singleElement().satisfies(dynamic -> {
            assertThat(dynamic.getPrototypeNumber()).isEqualTo("样车001");
            assertThat(dynamic.getPartUsedFlag()).isEqualTo("Y");
        });
    }

    @Test
    @DisplayName("表头缺固定列 → 整份拒绝，异常透出到调用方")
    void propagatesMissingFixedColumn() throws IOException {
        MockMultipartFile file = xlsx("bad.xlsx", List.of("项目", "阶段", "biw001"),
                List.of(List.of("p", "s", 1)));

        assertThatThrownBy(() -> service.importDynamic(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 缺少必填固定列");
    }

    @Test
    @DisplayName("取流失败按 IOException 抛出，不包装成别的异常")
    void propagatesIoException() throws IOException {
        MultipartFile broken = mock(MultipartFile.class);
        when(broken.getInputStream()).thenThrow(new IOException("stream closed"));

        assertThatThrownBy(() -> service.importDynamic(broken))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("stream closed");
    }

}