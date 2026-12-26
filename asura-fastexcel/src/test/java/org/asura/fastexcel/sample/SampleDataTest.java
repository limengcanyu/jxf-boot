package org.asura.fastexcel.sample;

import org.asura.common.vo.DynamicFieldObjectRespVO;
import org.asura.fastexcel.vo.FixedFieldObjectRespVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 样例数据是给 {@code /export/export-excel} 用的"没有数据库也能点开看效果"的假数据，
 * 但它决定了导出演示里动态列到底有哪几列，改坏了接口照样 200、只是表里少了列。
 */
@DisplayName("样例数据：导出演示的内容")
class SampleDataTest {

    @Test
    @DisplayName("动态列样例：2 行，动态列并集是 biw001 ~ biw004")
    void dynamicRows() {
        List<DynamicFieldObjectRespVO> rows = DynamicColumnSampleData.biwSysVehicleBomRows();

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getProject()).isEqualTo("project001");
        assertThat(rows.get(1).getProject()).isEqualTo("project002");
        assertThat(rows).allSatisfy(row -> assertThat(row.getBiwSysVehicleBomQuantityList()).isNotEmpty());
        assertThat(DynamicFieldObjectRespVO.getDynamicFieldList(rows))
                .containsExactlyInAnyOrder("biw001", "biw002", "biw003", "biw004");
        // 数量本身也要钉：删掉 setQuantity 后列还在、行还在，只是每格数量变成 null/0，导出看着像"没填数"
        assertThat(rows.get(0).getBiwSysVehicleBomQuantityList())
                .extracting(item -> item.getBodyNumber() + "=" + item.getQuantity())
                .containsExactly("biw001=1", "biw003=3", "biw002=2", "biw004=4");
        assertThat(rows.get(1).getBiwSysVehicleBomQuantityList())
                .extracting(item -> item.getBodyNumber() + "=" + item.getQuantity())
                .containsExactly("biw001=5", "biw002=6", "biw003=7");
    }

    @Test
    @DisplayName("固定列样例：2 行，项目/阶段/标识齐全")
    void fixedRows() {
        List<FixedFieldObjectRespVO> rows = FixedColumnSampleData.rows();

        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(FixedFieldObjectRespVO::getProject)
                .containsExactly("project001", "project002");
        assertThat(rows).extracting(FixedFieldObjectRespVO::getIdentifier)
                .containsExactly("bli001", "bli002");
        assertThat(rows).allSatisfy(row -> assertThat(row.getStage()).startsWith("stage"));
    }

}