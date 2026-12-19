package org.asura.fastexcel.dto;

import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 返回体从"一段拼了 JSON 的字符串"换成 record 之后，字段名就是前端契约：
 * {@code fileName / rowCount / rows[rowNum, fixedColumn, dynamicColumns]} 少一个前端就白屏。
 */
@DisplayName("ImportResult：导入结果契约")
class ImportResultTest {

    @Test
    @DisplayName("三层结构（文件名 / 行数 / 逐行结果）都能原样读回")
    void exposesAllFields() {
        ExcelFixedColumnVO fixed = new ExcelFixedColumnVO();
        fixed.setProject("project001");
        ImportResult.Row<ExcelFixedColumnVO, ExcelDynamicColumnVO> row =
                new ImportResult.Row<>(2, fixed, List.of());
        ImportResult<ExcelFixedColumnVO, ExcelDynamicColumnVO> result =
                new ImportResult<>("demo.xlsx", 1, List.of(row));

        assertThat(result.fileName()).isEqualTo("demo.xlsx");
        assertThat(result.rowCount()).isEqualTo(1);
        assertThat(result.rows()).singleElement().satisfies(only -> {
            assertThat(only.rowNum()).isEqualTo(2);
            assertThat(only.fixedColumn().getProject()).isEqualTo("project001");
            assertThat(only.dynamicColumns()).isEmpty();
        });
    }

}