package org.asura.fastexcel.util;

import cn.idev.excel.context.AnalysisContext;
import cn.idev.excel.enums.RowTypeEnum;
import cn.idev.excel.read.metadata.holder.ReadRowHolder;
import org.asura.fastexcel.exception.ExcelImportException;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.asura.fastexcel.vo.OrderExcelDynamicColumnVO;
import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 宽表拆窄表的核心：固定列按表头名认列，其余列全部变成 {@code (head, value)} 明细。
 *
 * <p>两条最容易漏的边界：**表头缺固定列要整份拒掉**（否则后面每一行的该字段都是空，
 * 用户以为导入成功）；**空单元格不生成明细**（否则每行都挂一串 null 明细，行数翻几倍）。
 */
@DisplayName("ExcelDataGenericAnalysisEventListener：宽表拆窄表")
class ExcelDataGenericAnalysisEventListenerTest {

    private final List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = new ArrayList<>();

    private final ExcelDataGenericAnalysisEventListener<ExcelFixedColumnVO, ExcelDynamicColumnVO> listener =
            new ExcelDataGenericAnalysisEventListener<>(rows, new ExcelFixedColumnVO(),
                    new ExcelDynamicColumnVO(), 100);

    private static AnalysisContext contextAt(int rowIndex) {
        AnalysisContext context = mock(AnalysisContext.class);
        ReadRowHolder holder = new ReadRowHolder(rowIndex, RowTypeEnum.DATA, null, null);
        when(context.readRowHolder()).thenReturn(holder);
        return context;
    }

    private static Map<Integer, String> head(String... cells) {
        Map<Integer, String> head = new HashMap<>();
        for (int i = 0; i < cells.length; i++) {
            head.put(i, cells[i]);
        }
        return head;
    }

    private static Map<Integer, String> rowOf(String... cells) {
        Map<Integer, String> row = new HashMap<>();
        for (int i = 0; i < cells.length; i++) {
            row.put(i, cells[i]);
        }
        return row;
    }

    private void readHead(String... cells) {
        listener.invokeHeadMap(head(cells), contextAt(0));
    }

    @Test
    @DisplayName("表头里认得出的进固定列，认不出的按列顺序排成动态列")
    void splitsHeadIntoTfixedAndDynamic() {
        readHead("项目", "阶段", "标识", "备注", "biw001", "biw002");

        assertThat(listener.getDynamicColumnHeads()).containsExactly(
                Map.entry(4, "biw001"), Map.entry(5, "biw002"));
    }

    @Test
    @DisplayName("表头缺固定列就整份拒掉，并指出缺了哪几列")
    void rejectsHeadMissingFixedColumns() {
        assertThatThrownBy(() -> readHead("项目", "阶段", "biw001"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 缺少必填固定列")
                .hasMessageContaining("标识")
                .hasMessageContaining("备注");
    }

    @Test
    @DisplayName("超出表头范围的单元格有数据时必须报错，不能静默丢掉")
    void rejectsDataBeyondHead() {
        readHead("项目", "阶段", "标识", "备注", "biw001");

        // 第 6 列（索引 5）在表头里根本不存在：这一格的值既进不了固定列也成不了动态列，
        // 不做检查就会安静消失——用户看到"导入成功、2 行"，实际少了一整个零件号的数量
        assertThatThrownBy(() -> listener.invoke(
                rowOf("P1", "S1", "ID-1", "", "3", "9"), contextAt(1)))
                .isInstanceOf(ExcelImportException.class)
                .hasMessageContaining("第6列")
                .hasMessageContaining("表头");
    }

    @Test
    @DisplayName("超出表头范围但格子是空的：静默跳过，不算错")
    void toleratesBlankCellBeyondHead() {
        readHead("项目", "阶段", "标识", "备注", "biw001");

        listener.invoke(rowOf("P1", "S1", "ID-1", "", "3", "  "), contextAt(1));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getDynamicColumns()).hasSize(1);
    }

    @Test
    @DisplayName("表头为 null 的列不当动态列（列名是空串的明细没法用），列空着就安静跳过")
    void toleratesNullHeadCell() {
        readHead("项目", "阶段", "标识", "备注", null);

        assertThat(listener.getDynamicColumnHeads()).isEmpty();
        listener.invoke(rowOf("p1", "s1", "i1", "r1", ""), contextAt(1));
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getDynamicColumns()).isEmpty();
    }

    @Test
    @DisplayName("表头为空但那一列有数据：明确指出第几列，而不是「动态列[] 名称为必填」")
    void rejectsDataUnderBlankHead() {
        readHead("项目", "阶段", "标识", "备注", "");

        assertThatThrownBy(() -> listener.invoke(rowOf("p1", "s1", "i1", "r1", "有值"), contextAt(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("第2行")
                .hasMessageContaining("第5列")
                .hasMessageContaining("表头为空");
    }

    @Test
    @DisplayName("整张表没有表头（比如把 txt 改名成 xlsx）时报「没有表头」，不报「缺少全部固定列」")
    void rejectsHeadWithoutAnyHeader() {
        assertThatThrownBy(() -> listener.invokeHeadMap(new HashMap<>(), contextAt(0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("没有表头")
                .hasMessageNotContaining("缺少必填固定列");
    }

    @Test
    @DisplayName("一行数据：固定列按表头名取，动态列只取有值的单元格，行号按 Excel 计")
    void buildsFixedAndDynamicColumns() {
        readHead("项目", "阶段", "标识", "备注", "biw001", "biw002");

        listener.invoke(rowOf("project001", "stage001", "bli001", "备注一", "1", "  "), contextAt(1));

        assertThat(rows).hasSize(1);
        ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> row = rows.get(0);
        assertThat(row.getRowNum()).as("表头是第 1 行，第一条数据是第 2 行").isEqualTo(2);
        assertThat(row.getFixedColumn().getProject()).isEqualTo("project001");
        assertThat(row.getFixedColumn().getStage()).isEqualTo("stage001");
        assertThat(row.getFixedColumn().getIdentifier()).isEqualTo("bli001");
        assertThat(row.getFixedColumn().getRemark()).isEqualTo("备注一");

        assertThat(row.getDynamicColumns()).singleElement().satisfies(dynamic -> {
            assertThat(dynamic.getColumnName()).isEqualTo("biw001");
            assertThat(dynamic.getColumnValue()).isEqualTo("1");
            assertThat(dynamic.getProject()).as("动态列要带上所属项目/阶段").isEqualTo("project001");
            assertThat(dynamic.getStage()).isEqualTo("stage001");
        });
    }

    @Test
    @DisplayName("空行、全空白行不产生数据行")
    void skipsEmptyRows() {
        readHead("项目", "阶段", "标识", "备注");

        listener.invoke(new HashMap<>(), contextAt(1));
        listener.invoke(rowOf("  ", " ", null, ""), contextAt(2));

        assertThat(rows).isEmpty();
    }

    @Test
    @DisplayName("超过行数上限立刻拒绝，不把整份表读完再报错")
    void rejectsWhenExceedingMaxRows() {
        ExcelDataGenericAnalysisEventListener<ExcelFixedColumnVO, ExcelDynamicColumnVO> limited =
                new ExcelDataGenericAnalysisEventListener<>(rows, new ExcelFixedColumnVO(),
                        new ExcelDynamicColumnVO(), 1);
        limited.invokeHeadMap(head("项目", "阶段", "标识", "备注"), contextAt(0));

        limited.invoke(rowOf("p1", "s1", "i1", "r1"), contextAt(1));

        assertThatThrownBy(() -> limited.invoke(rowOf("p2", "s2", "i2", "r2"), contextAt(2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("数据行超过上限 1 行");
        assertThat(rows).hasSize(1);
    }

    @Test
    @DisplayName("解析结束只记规模，不再把整份结果打进日志")
    void doAfterAllAnalysedKeepsRowsUntouched() {
        readHead("项目", "阶段", "标识", "备注");
        listener.invoke(rowOf("p1", "s1", "i1", "r1"), contextAt(1));

        listener.doAfterAllAnalysed(contextAt(1));

        assertThat(rows).hasSize(1);
    }

    @Test
    @DisplayName("解析异常原样抛出，带行号的提示只是日志")
    void onExceptionRethrows() {
        IllegalStateException boom = new IllegalStateException("格式损坏");

        assertThatThrownBy(() -> listener.onException(boom, contextAt(3))).isSameAs(boom);
    }

    @Test
    @DisplayName("数字列里写 1.0 认作 1；写 abc 时报第几行哪一列，而不是 500")
    void numericCellFailuresCarryRowAndColumn() {
        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> bomRows = new ArrayList<>();
        ExcelDataGenericAnalysisEventListener<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> bomListener =
                new ExcelDataGenericAnalysisEventListener<>(bomRows, new OrderExcelFixedColumnVO(),
                        new OrderExcelDynamicColumnVO(), 100);
        bomListener.invokeHeadMap(head("序号", "PSS", "FG", "POS", "层级", "零件号", "零件英文名称",
                "零件中文名称", "用量", "样车001"), contextAt(0));

        bomListener.invoke(rowOf("1.0", "050", "2600", "020", "2", "6608107027", "EN", "CN", "3.0", "Y"),
                contextAt(1));
        assertThat(bomRows).singleElement()
                .satisfies(row -> assertThat(row.getFixedColumn().getSerialNumber()).isEqualTo(1L));

        assertThatThrownBy(() -> bomListener.invoke(
                rowOf("abc", "050", "2600", "020", "2", "6608107027", "EN", "CN", "1", "Y"), contextAt(2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("第3行")
                .hasMessageContaining("[序号]")
                .hasMessageContaining("[abc]");
    }

    @Test
    @DisplayName("BOM 模板：动态列是「样车编号」，值取是否使用零件")
    void buildsBomDynamicColumns() {
        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> bomRows = new ArrayList<>();
        ExcelDataGenericAnalysisEventListener<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> bomListener =
                new ExcelDataGenericAnalysisEventListener<>(bomRows, new OrderExcelFixedColumnVO(),
                        new OrderExcelDynamicColumnVO(), 100);
        bomListener.invokeHeadMap(head("序号", "PSS", "FG", "POS", "层级", "零件号", "零件英文名称",
                "零件中文名称", "用量", "样车001", "样车002"), contextAt(0));

        bomListener.invoke(rowOf("1", "050", "2600", "020", "1", "6608107027", "EXPANSION TANK ASSY",
                "膨胀水壶总成", "2", "Y", ""), contextAt(1));

        assertThat(bomListener.getDynamicColumnHeads()).containsExactly(Map.entry(9, "样车001"),
                Map.entry(10, "样车002"));
        assertThat(bomRows).singleElement().satisfies(row -> {
            assertThat(row.getFixedColumn().getSerialNumber()).isEqualTo(1L);
            assertThat(row.getFixedColumn().getUsageQuantity()).isEqualTo(2);
            assertThat(row.getFixedColumn().getPartChineseName()).isEqualTo("膨胀水壶总成");
            assertThat(row.getDynamicColumns()).singleElement().satisfies(dynamic -> {
                assertThat(dynamic.getPrototypeNumber()).isEqualTo("样车001");
                assertThat(dynamic.getPartUsedFlag()).isEqualTo("Y");
                assertThat(dynamic.getPartNumber()).isEqualTo("6608107027");
                assertThat(dynamic.getUsageQuantity()).isEqualTo(2);
            });
        });
    }

    @Test
    @DisplayName("VO 的字段映射指向一个表头没声明的列：那一格按空处理，不是 NPE")
    void fieldMappedToUndeclaredColumnReadsAsEmpty() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> captured = new ArrayList<>();
        ExcelDataGenericAnalysisEventListener<ExcelFixedColumnVO, ExcelDynamicColumnVO> ghostListener =
                new ExcelDataGenericAnalysisEventListener<>(captured, new GhostColumnVo(),
                        new ExcelDynamicColumnVO(), 100);

        ghostListener.invokeHeadMap(head("项目", "阶段", "标识", "备注"), contextAt(0));
        ghostListener.invoke(rowOf("P1", "S1", "I1", "R1"), contextAt(1));

        ExcelFixedColumnVO fixed = captured.getFirst().getFixedColumn();
        assertThat(fixed.getProject()).isEqualTo("P1");
        // identifier 被一条指向不存在的列映射覆盖成空——这正说明缺列时按空处理，而不是抛异常
        assertThat(fixed.getIdentifier()).isEmpty();
    }

    @Test
    @DisplayName("列号为 null 的格子不算越界：否则拼报错文案时 columnIndex + 1 会 NPE，提示变成 500")
    void nullColumnIndexIsNotOutsideHead() {
        Map<Integer, String> headByIndex = new HashMap<>();
        headByIndex.put(0, "零件号");

        assertThat(ExcelDataGenericAnalysisEventListener.isOutsideHead(null, headByIndex)).isFalse();
        assertThat(ExcelDataGenericAnalysisEventListener.isOutsideHead(0, headByIndex)).isFalse();
        assertThat(ExcelDataGenericAnalysisEventListener.isOutsideHead(7, headByIndex)).isTrue();
    }

    /** 故意把 identifier 映射到一个 getHeadToIndexName() 里没有的列名，模拟 VO 配置写错。 */
    static class GhostColumnVo extends ExcelFixedColumnVO {

        @Override
        public Map<String, String> getFieldNameToIndexName() {
            Map<String, String> mapping = new java.util.LinkedHashMap<>(super.getFieldNameToIndexName());
            mapping.put("identifier", "ghostColumnIndex");
            return mapping;
        }
    }
}
