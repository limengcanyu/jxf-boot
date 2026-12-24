package org.asura.common.vo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 动态列导出的三个纯函数：取列、拼表头、拼数据行。
 */
class DynamicFieldObjectRespVOTest {

    private static DynamicFieldObjectQuantityRespVO quantity(String bodyNumber, Integer quantity) {
        DynamicFieldObjectQuantityRespVO vo = new DynamicFieldObjectQuantityRespVO();
        vo.setBodyNumber(bodyNumber);
        vo.setQuantity(quantity);
        return vo;
    }

    private static DynamicFieldObjectRespVO row(String project, String stage, String identifier,
                                                DynamicFieldObjectQuantityRespVO... quantities) {
        DynamicFieldObjectRespVO vo = new DynamicFieldObjectRespVO();
        vo.setProject(project);
        vo.setStage(stage);
        vo.setIdentifier(identifier);
        vo.setBiwSysVehicleBomQuantityList(new ArrayList<>(List.of(quantities)));
        return vo;
    }

    private static List<DynamicFieldObjectRespVO> twoRows() {
        return List.of(
                row("project001", "stage001", "bli001",
                        quantity("biw001", 1), quantity("biw003", 3), quantity("biw002", 2)),
                row("project002", "stage002", "bli002",
                        quantity("biw001", 5), quantity("biw002", 6)));
    }

    @Test
    @DisplayName("取列：跨行去重并按字典序排序")
    void dynamicFieldListDeduplicatesAndSorts() {
        assertThat(DynamicFieldObjectRespVO.getDynamicFieldList(twoRows()))
                .containsExactly("biw001", "biw002", "biw003");
    }

    @Test
    @DisplayName("取列：上游为 null 或空时返回空列表")
    void dynamicFieldListHandlesNullAndEmpty() {
        assertThat(DynamicFieldObjectRespVO.getDynamicFieldList(null)).isEmpty();
        assertThat(DynamicFieldObjectRespVO.getDynamicFieldList(List.of())).isEmpty();
    }

    @Test
    @DisplayName("取列：明细为空的行走跳过，不参与取列")
    void dynamicFieldListSkipsRowWithoutDetails() {
        DynamicFieldObjectRespVO empty = row("project003", "stage003", "bli003");
        empty.getBiwSysVehicleBomQuantityList().clear();

        assertThat(DynamicFieldObjectRespVO.getDynamicFieldList(List.of(twoRows().get(0), empty)))
                .containsExactly("biw001", "biw002", "biw003");
    }

    @Test
    @DisplayName("取列：返回的列表可以继续追加，空与非空两种输入行为一致")
    void dynamicFieldListResultIsMutableInBothBranches() {
        List<String> withData = DynamicFieldObjectRespVO.getDynamicFieldList(twoRows());
        List<String> emptyData = DynamicFieldObjectRespVO.getDynamicFieldList(null);

        assertThat(withData).isInstanceOf(ArrayList.class);
        assertThat(emptyData).isInstanceOf(ArrayList.class);
    }

    @Test
    @DisplayName("表头：前三列固定为项目/阶段/标识，之后按传入顺序追加动态列")
    void headAppendsDynamicColumnsAfterFixedThree() {
        List<List<String>> head = DynamicFieldObjectRespVO.getHead(List.of("biw003", "biw001"));

        assertThat(head).containsExactly(
                List.of("项目"), List.of("阶段"), List.of("标识"),
                List.of("biw003"), List.of("biw001"));
    }

    @Test
    @DisplayName("表头：没有动态列时只有三列")
    void headWithNullDynamicFieldList() {
        assertThat(DynamicFieldObjectRespVO.getHead(null))
                .containsExactly(List.of("项目"), List.of("阶段"), List.of("标识"));
    }

    @Test
    @DisplayName("数据行：按动态列顺序取值，该行没有的列填空串")
    void dataAlignsValuesToDynamicColumns() {
        List<List<Object>> data = DynamicFieldObjectRespVO.getData(
                List.of("biw001", "biw002", "biw003"), twoRows());

        assertThat(data).hasSize(2);
        assertThat(data.get(0)).containsExactly("project001", "stage001", "bli001", 1, 2, 3);
        assertThat(data.get(1)).containsExactly("project002", "stage002", "bli002", 5, 6, "");
    }

    @Test
    @DisplayName("数据行：上游为 null 时返回空表而不是抛 NPE")
    void dataWithNullRowList() {
        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), null)).isEmpty();
    }

    @Test
    @DisplayName("数据行：动态列为 null 时返回空表而不是抛 NPE")
    void dataWithNullDynamicFieldList() {
        assertThat(DynamicFieldObjectRespVO.getData(null, twoRows())).hasSize(2);
        assertThat(DynamicFieldObjectRespVO.getData(null, twoRows()).get(0))
                .containsExactly("project001", "stage001", "bli001");
    }

    @Test
    @DisplayName("数据行：同一行里重复的零件号先到先得，不覆盖也不丢整行")
    void dataWithDuplicateBodyNumberKeepsFirst() {
        List<DynamicFieldObjectRespVO> rows = List.of(
                row("project001", "stage001", "bli001", quantity("biw001", 1), quantity("biw001", 99)));

        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), rows).get(0))
                .containsExactly("project001", "stage001", "bli001", 1);
    }

    @Test
    @DisplayName("数据行：数量为 null 的格子填空串")
    void dataWithNullQuantity() {
        List<DynamicFieldObjectRespVO> rows = List.of(
                row("project001", "stage001", "bli001", quantity("biw001", null)));

        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), rows).get(0))
                .containsExactly("project001", "stage001", "bli001", "");
    }

    @Test
    @DisplayName("数据行：空列表返回空表，与 null 一致")
    void dataWithEmptyRowList() {
        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), List.of())).isEmpty();
    }

    @Test
    @DisplayName("数据行：列表里的 null 行跳过，不影响后面行的列对齐")
    void dataSkipsNullRow() {
        List<DynamicFieldObjectRespVO> rows = new ArrayList<>();
        rows.add(null);
        rows.add(row("project001", "stage001", "bli001", quantity("biw001", 1)));
        rows.add(null);

        List<List<Object>> data = DynamicFieldObjectRespVO.getData(List.of("biw001", "biw002"), rows);

        assertThat(data).hasSize(1);
        assertThat(data.get(0)).containsExactly("project001", "stage001", "bli001", 1, "");
    }

    @Test
    @DisplayName("数据行：明细里零件号为 null 的条目被忽略，不会挤占列位")
    void dataIgnoresDetailWithoutBodyNumber() {
        List<DynamicFieldObjectRespVO> rows = List.of(
                row("project001", "stage001", "bli001",
                        quantity(null, 42), quantity("biw001", 1)));

        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), rows).get(0))
                .containsExactly("project001", "stage001", "bli001", 1);
    }

    @Test
    @DisplayName("数据行：某行明细为 null 时只填固定三列，不抛 NPE")
    void dataWithNullDetailList() {
        DynamicFieldObjectRespVO row = row("project001", "stage001", "bli001");
        row.setBiwSysVehicleBomQuantityList(null);

        assertThat(DynamicFieldObjectRespVO.getData(List.of("biw001"), List.of(row)).get(0))
                .containsExactly("project001", "stage001", "bli001", "");
    }

    @Test
    @DisplayName("表头遇到 null 列名时给空列，不抛 NPE（同类的 getData 早就容忍了）")
    void getHeadToleratesNullColumn() {
        List<List<String>> head = DynamicFieldObjectRespVO.getHead(
                java.util.Arrays.asList("biw001", null, "biw002"));

        assertThat(head).hasSize(6);
        assertThat(head.get(3)).containsExactly("biw001");
        assertThat(head.get(4)).as("null 列名当空表头，不能 List.of(null) 炸掉整张表").containsExactly("");
        assertThat(head.get(5)).containsExactly("biw002");
    }

    // ---------- 下面两条是变异测试（PIT）抓出来的空洞 ----------

    @Test
    @DisplayName("空结果必须是可变列表：调用方拿到后往里补行是正常用法")
    void emptyDataIsMutable() {
        // PIT 把 `return rowList` 换成 `Collections.emptyList()`，所有测试仍然全绿——
        // `isEmpty()` 对两者一样。差别在调用方：不可变列表在 add 时抛
        // UnsupportedOperationException，而且栈里看不出是这个静态方法返回的。
        List<List<Object>> data = DynamicFieldObjectRespVO.getData(List.of("biw001"), List.of());

        assertThatCode(() -> data.add(List.of("x"))).doesNotThrowAnyException();
        assertThat(data).hasSize(1);
    }

    @Test
    @DisplayName("列名是 null 时该列必须为空串，不能把 bodyNumber 为 null 的条目配上去")
    void nullColumnNameNeverMatchesNullBodyNumber() {
        // PIT 把 filter 里的 `bodyNumber != null` 改成恒 true，测试全绿——因为 collect 用的是
        // LinkedHashMap，允许 null 键，而那之后没有任何列名是 null，多出来的 null 键永远不会被查到。
        // 一旦列名里混了一个 null（上游导出的动态列是从 Map key 来的，很容易出现），
        // 这一列就会显示某个 bodyNumber 丢失的条目的数量：张冠李戴，比空着更糟。
        List<DynamicFieldObjectRespVO> rows = List.of(
                row("project001", "stage001", "bli001", quantity(null, 7), quantity("biw001", 1)));

        List<List<Object>> data = DynamicFieldObjectRespVO.getData(
                java.util.Arrays.asList("biw001", null), rows);

        assertThat(data.get(0)).containsExactly("project001", "stage001", "bli001", 1, "");
    }

}
