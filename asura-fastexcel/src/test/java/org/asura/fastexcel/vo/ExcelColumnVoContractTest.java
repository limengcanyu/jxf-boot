package org.asura.fastexcel.vo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * VO 自己声明"我的哪个属性对应哪个表头/哪个列索引"，解析器完全依赖这几张映射表。
 * 所以这里断言的是**映射一致**，不是"getter 能返回自己刚 set 的值"：
 * {@code getHeadToIndexName} 与 {@code getIndexNameToHead} 必须互逆，
 * {@code getFieldNameToIndexName} 的值域必须落在 {@code getIndexNameToIndexValue} 的键集里——
 * 任何一处漏写，解析时那一列就永远读到空字符串，而接口照样返回 200。
 */
@DisplayName("Excel VO：表头/索引映射契约")
class ExcelColumnVoContractTest {

    @Test
    @DisplayName("通用固定列：4 列映射互逆，字段名全部有对应索引")
    void genericFixedColumnMapping() {
        ExcelFixedColumnVO vo = new ExcelFixedColumnVO();

        Map<String, String> headToIndex = vo.getHeadToIndexName();
        Map<String, String> indexToHead = vo.getIndexNameToHead();
        Map<String, Integer> indexToColumn = vo.getIndexNameToIndexValue();
        Map<String, String> fieldToIndex = vo.getFieldNameToIndexName();

        assertThat(headToIndex).containsExactly(
                Map.entry("项目", "projectColumnIndex"), Map.entry("阶段", "stageColumnIndex"),
                Map.entry("标识", "identifierColumnIndex"), Map.entry("备注", "remarkColumnIndex"));
        headToIndex.forEach((head, indexName) -> assertThat(indexToHead).containsEntry(indexName, head));
        assertThat(indexToColumn).containsOnlyKeys(headToIndex.values());
        assertThat(indexToColumn.values()).as("表头还没读，列索引一律 -1").allMatch(i -> i == -1);
        assertThat(fieldToIndex).containsExactly(
                Map.entry("project", "projectColumnIndex"), Map.entry("stage", "stageColumnIndex"),
                Map.entry("identifier", "identifierColumnIndex"), Map.entry("remark", "remarkColumnIndex"));
        assertThat(indexToColumn).containsKeys(fieldToIndex.values().toArray(String[]::new));

        vo.setProject("p");
        vo.setStage("s");
        vo.setIdentifier("i");
        vo.setRemark("r");
        assertThat(vo).extracting(ExcelFixedColumnVO::getProject, ExcelFixedColumnVO::getStage,
                ExcelFixedColumnVO::getIdentifier, ExcelFixedColumnVO::getRemark)
                .containsExactly("p", "s", "i", "r");
    }

    @Test
    @DisplayName("BOM 固定列：9 列映射互逆，序号/层级/用量是数字类型")
    void bomFixedColumnMapping() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();

        Map<String, String> headToIndex = vo.getHeadToIndexName();
        Map<String, String> indexToHead = vo.getIndexNameToHead();
        Map<String, Integer> indexToColumn = vo.getIndexNameToIndexValue();
        Map<String, String> fieldToIndex = vo.getFieldNameToIndexName();

        assertThat(headToIndex).containsExactly(
                Map.entry("序号", "serialNumberColumnIndex"), Map.entry("PSS", "pssColumnIndex"),
                Map.entry("FG", "fgColumnIndex"), Map.entry("POS", "posColumnIndex"),
                Map.entry("层级", "levelColumnIndex"), Map.entry("零件号", "partNumberColumnIndex"),
                Map.entry("零件英文名称", "partEnglishNameColumnIndex"),
                Map.entry("零件中文名称", "partChineseNameColumnIndex"), Map.entry("用量", "usageQuantityColumnIndex"));
        headToIndex.forEach((head, indexName) -> assertThat(indexToHead).containsEntry(indexName, head));
        assertThat(indexToColumn).containsOnlyKeys(headToIndex.values());
        assertThat(indexToColumn.values()).allMatch(i -> i == -1);
        assertThat(fieldToIndex).hasSize(9);
        assertThat(indexToColumn).containsKeys(fieldToIndex.values().toArray(String[]::new));

        vo.setSerialNumber(5L);
        vo.setPss("050");
        vo.setFg("2600");
        vo.setPos("020");
        vo.setLevel(1);
        vo.setPartNumber("6608107027");
        vo.setPartEnglishName("EXPANSION TANK ASSY");
        vo.setPartChineseName("膨胀水壶总成");
        vo.setUsageQuantity(2);
        vo.setVehiclePartsList(List.of(new OrderExcelDynamicColumnVO()));
        assertThat(vo.getSerialNumber()).isEqualTo(5L);
        assertThat(vo.getLevel()).isEqualTo(1);
        assertThat(vo.getUsageQuantity()).isEqualTo(2);
        assertThat(vo.getPartChineseName()).isEqualTo("膨胀水壶总成");
        assertThat(vo.getVehiclePartsList()).hasSize(1);
    }

    @Test
    @DisplayName("通用动态列：关联固定列的项目/阶段，head/value 落在 columnName/columnValue")
    void genericDynamicColumnMapping() {
        ExcelDynamicColumnVO vo = new ExcelDynamicColumnVO();

        assertThat(vo.getFixedColumnFieldNameToIndexName()).containsExactly(
                Map.entry("project", "projectColumnIndex"), Map.entry("stage", "stageColumnIndex"));
        assertThat(vo.getDynamicColumnFieldName()).containsExactly(
                Map.entry("head", "columnName"), Map.entry("value", "columnValue"));

        vo.setProject("p");
        vo.setStage("s");
        vo.setColumnName("biw001");
        vo.setColumnValue("1");
        assertThat(vo).extracting(ExcelDynamicColumnVO::getProject, ExcelDynamicColumnVO::getStage,
                ExcelDynamicColumnVO::getColumnName, ExcelDynamicColumnVO::getColumnValue)
                .containsExactly("p", "s", "biw001", "1");
    }

    @Test
    @DisplayName("BOM 动态列：关联零件号/用量，head/value 落在样车编号/是否使用零件")
    void bomDynamicColumnMapping() {
        OrderExcelDynamicColumnVO vo = new OrderExcelDynamicColumnVO();

        assertThat(vo.getFixedColumnFieldNameToIndexName()).containsExactly(
                Map.entry("partNumber", "partNumberColumnIndex"),
                Map.entry("usageQuantity", "usageQuantityColumnIndex"));
        assertThat(vo.getDynamicColumnFieldName()).containsExactly(
                Map.entry("head", "prototypeNumber"), Map.entry("value", "partUsedFlag"));

        vo.setPartNumber("6608107027");
        vo.setUsageQuantity(2);
        vo.setPrototypeNumber("样车001");
        vo.setPartUsedFlag("Y");
        assertThat(vo).extracting(OrderExcelDynamicColumnVO::getPartNumber,
                OrderExcelDynamicColumnVO::getUsageQuantity, OrderExcelDynamicColumnVO::getPrototypeNumber,
                OrderExcelDynamicColumnVO::getPartUsedFlag)
                .containsExactly("6608107027", 2, "样车001", "Y");
    }

    @Test
    @DisplayName("行 VO：固定列 / 动态列 / 行号三件套可读可写")
    void dataVoRoundTrip() {
        ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> row = new ExcelDataVO<>();
        ExcelFixedColumnVO fixed = new ExcelFixedColumnVO();
        fixed.setProject("p");
        row.setFixedColumn(fixed);
        row.setDynamicColumns(List.of(new ExcelDynamicColumnVO()));
        row.setRowNum(7);

        assertThat(row.getFixedColumn().getProject()).isEqualTo("p");
        assertThat(row.getDynamicColumns()).hasSize(1);
        assertThat(row.getRowNum()).isEqualTo(7);
    }

    @Test
    @DisplayName("接口本身不预置默认实现，四张映射表必须由 VO 自己给全")
    void ableInterfacesAreContracts() {
        assertThat(ExcelFixedColumnAble.class.isInterface()).isTrue();
        assertThat(ExcelDynamicColumnAble.class.isInterface()).isTrue();
        assertThat(new ExcelFixedColumnVO()).isInstanceOf(ExcelFixedColumnAble.class);
        assertThat(new OrderExcelFixedColumnVO()).isInstanceOf(ExcelFixedColumnAble.class);
        assertThat(new ExcelDynamicColumnVO()).isInstanceOf(ExcelDynamicColumnAble.class);
        assertThat(new OrderExcelDynamicColumnVO()).isInstanceOf(ExcelDynamicColumnAble.class);
    }

}