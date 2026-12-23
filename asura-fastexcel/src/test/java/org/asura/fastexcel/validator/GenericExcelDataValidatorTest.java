package org.asura.fastexcel.validator;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.asura.fastexcel.config.FastExcelProperties;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.asura.fastexcel.vo.OrderExcelDynamicColumnVO;
import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 校验器本身是 Spring bean，但逻辑只依赖一个 {@link Validator}——
 * 这里手工建一个就够了，不用起容器。
 */
@DisplayName("GenericExcelDataValidator：JSR-380 行校验")
class GenericExcelDataValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private GenericExcelDataValidator validatorWith(int maxErrorRows) {
        return new GenericExcelDataValidator(validator, new FastExcelProperties(50000, maxErrorRows));
    }

    private ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> row(int rowNum,
                                                                    String project,
                                                                    String stage,
                                                                    String identifier) {
        ExcelFixedColumnVO fixed = new ExcelFixedColumnVO();
        fixed.setProject(project);
        fixed.setStage(stage);
        fixed.setIdentifier(identifier);

        ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO> row = new ExcelDataVO<>();
        row.setFixedColumn(fixed);
        row.setDynamicColumns(new ArrayList<>());
        row.setRowNum(rowNum);
        return row;
    }

    @Test
    @DisplayName("合格的行不报错")
    void passValidRow() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows =
                List.of(row(2, "P1", "S1", "ID-1"));

        assertThat(validatorWith(20).validate(rows)).isEmpty();
    }

    @Test
    @DisplayName("固定列缺值，错误挂在 Excel 行号上")
    void catchMissingFixedColumn() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = List.of(
                row(2, "P1", "S1", "ID-1"),
                row(3, "P1", "", "ID-2"));

        Map<Integer, List<String>> errors = validatorWith(20).validate(rows);

        assertThat(errors).containsOnlyKeys(3);
        assertThat(errors.get(3)).anySatisfy(message -> assertThat(message).contains("阶段"));
    }

    @Test
    @DisplayName("动态列报错要带上那一列的表头名")
    void dynamicColumnErrorCarriesHead() {
        ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> row = new ExcelDataVO<>();
        OrderExcelFixedColumnVO fixed = new OrderExcelFixedColumnVO();
        fixed.setSerialNumber(1L);
        fixed.setPss("050");
        fixed.setFg("2600");
        fixed.setPos("020");
        fixed.setPartNumber("6608107027");
        fixed.setPartEnglishName("TANK");
        fixed.setPartChineseName("膨胀水壶");
        fixed.setUsageQuantity(1);
        row.setFixedColumn(fixed);

        OrderExcelDynamicColumnVO dynamic = new OrderExcelDynamicColumnVO();
        dynamic.setPartNumber("");                 // 故意留空
        dynamic.setPrototypeNumber("样车编号1");    // 表头名
        row.setDynamicColumns(List.of(dynamic));
        row.setRowNum(5);

        Map<Integer, List<String>> errors = validatorWith(20).validate(List.of(row));

        assertThat(errors).containsOnlyKeys(5);
        assertThat(String.join("；", errors.get(5)))
                .contains("动态列[样车编号1]")
                .contains("零件号");
    }

    @Test
    @DisplayName("行号按 Excel 从上到下排列，不随哈希顺序飘")
    void errorsAreOrdered() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = List.of(
                row(9, "", "S1", "ID-1"),
                row(2, "", "S1", "ID-2"),
                row(5, "", "S1", "ID-3"));

        Map<Integer, List<String>> errors = validatorWith(20).validate(rows);

        assertThat(errors.keySet()).containsExactly(9, 2, 5);
    }

    @Test
    @DisplayName("错误行超过上限就停，并在消息里说明只显示了一部分")
    void stopAtMaxErrorRows() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            rows.add(row(i + 2, "", "S1", "ID-" + i));
        }

        GenericExcelDataValidator validator = validatorWith(3);
        assertThat(validator.validate(rows)).hasSize(3);

        assertThatThrownBy(() -> validator.validateAndThrow(rows))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 第2行")
                .hasMessageContaining("最多列出 3 行");
    }

    @Test
    @DisplayName("错误行数恰好等于上限且全表就这几行：不能谎报还有后续问题")
    void doesNotClaimMoreErrorsWhenExactlyAtLimit() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = List.of(
                row(2, "", "S1", "ID-1"),
                row(3, "", "S1", "ID-2"),
                row(4, "", "S1", "ID-3"));

        assertThatThrownBy(() -> validatorWith(3).validateAndThrow(rows))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 第4行")
                .hasMessageNotContaining("后续问题");
    }

    @Test
    @DisplayName("抛出的消息里行号是 Excel 里看得见的行号")
    void thrownMessageUsesExcelRowNumber() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = List.of(
                row(2, "P1", "S1", "ID-1"),
                row(3, "P1", "S1", ""));

        assertThatThrownBy(() -> validatorWith(20).validateAndThrow(rows))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Excel 第3行");
    }

    @Test
    @DisplayName("没有任何错误时不抛异常，正常导入")
    void noErrorsDoesNotThrow() {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = List.of(
                row(2, "P1", "S1", "ID-1"),
                row(3, "P2", "S2", "ID-2"));

        validatorWith(20).validateAndThrow(rows);
    }
}