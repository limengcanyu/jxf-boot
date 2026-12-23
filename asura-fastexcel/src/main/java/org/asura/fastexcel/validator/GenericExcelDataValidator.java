package org.asura.fastexcel.validator;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.asura.fastexcel.config.FastExcelProperties;
import org.asura.fastexcel.exception.ExcelImportException;
import org.asura.fastexcel.util.FastFieldSetter;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnAble;
import org.asura.fastexcel.vo.ExcelFixedColumnAble;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 用 JSR-380 注解校验解析出来的每一行。
 *
 * <p>原来自己 {@code Validation.buildDefaultValidatorFactory()} 建了一个 Validator，
 * 还顺手往 JVM 上挂了个 shutdown hook。那个工厂不认 Spring 的 MessageInterpolator 和
 * 请求 Locale——国际化文案、自定义消息模板全部失效。现在直接注入 Boot 自动配置的那个。
 */
@Component
public class GenericExcelDataValidator {

    private final Validator validator;
    private final int maxErrorRows;

    public GenericExcelDataValidator(Validator validator, FastExcelProperties properties) {
        this.validator = validator;
        this.maxErrorRows = properties.maxErrorRows();
    }

    /**
     * @return 行号 → 该行错误；行号有序（按 Excel 里从上到下）
     */
    public <T extends ExcelFixedColumnAble, D extends ExcelDynamicColumnAble>
    Map<Integer, List<String>> validate(List<ExcelDataVO<T, D>> rows) {
        return validateCapped(rows).errors();
    }

    /**
     * 校验结果：错误明细 + 是否因上限被截断（还有没检查到的行）。
     *
     * <p>{@code truncated} 必须由循环自己判断"后面还有行吗"，不能拿
     * {@code errors.size() >= maxErrorRows} 反推——错误行数恰好等于上限时反推会得出
     * "后面还有问题"，用户改完这 3 行重新导入，发现根本没有后续问题。</p>
     */
    private record ValidationResult(Map<Integer, List<String>> errors, boolean truncated) {
    }

    private <T extends ExcelFixedColumnAble, D extends ExcelDynamicColumnAble>
    ValidationResult validateCapped(List<ExcelDataVO<T, D>> rows) {
        // 原来是 HashMap，错误提示里的行号顺序随哈希值飘
        Map<Integer, List<String>> errors = new LinkedHashMap<>();
        boolean truncated = false;

        for (int i = 0; i < rows.size(); i++) {
            ExcelDataVO<T, D> row = rows.get(i);
            List<String> rowErrors = new ArrayList<>();

            Set<ConstraintViolation<T>> fixedViolations = validator.validate(row.getFixedColumn());
            fixedViolations.forEach(v -> rowErrors.add(v.getMessage()));

            // 固定列有问题就跳过动态列：固定列错了，动态列关联的项目/阶段必然也没意义
            if (rowErrors.isEmpty()) {
                List<D> dynamicColumns = row.getDynamicColumns();
                if (!CollectionUtils.isEmpty(dynamicColumns)) {
                    for (D dynamicColumn : dynamicColumns) {
                        Set<ConstraintViolation<D>> violations = validator.validate(dynamicColumn);
                        violations.forEach(v -> rowErrors.add(
                                "动态列[" + headOf(dynamicColumn) + "]：" + v.getMessage()));
                    }
                }
            }

            if (!rowErrors.isEmpty()) {
                errors.put(row.getRowNum(), rowErrors);
            }
            // 原来写死"错到 2 行就停"。一份 500 行的表要用户改 250 次才能看到全部问题。
            // 上限改成配置项，并且把"没显示完"如实告诉调用方。
            if (errors.size() >= maxErrorRows) {
                truncated = i < rows.size() - 1;
                break;
            }
        }

        return new ValidationResult(errors, truncated);
    }

    /**
     * 有错误就抛，异常消息里是"Excel 第 N 行：..."，行号与用户在 Excel 里看到的一致
     */
    public <T extends ExcelFixedColumnAble, D extends ExcelDynamicColumnAble>
    void validateAndThrow(List<ExcelDataVO<T, D>> rows) {
        ValidationResult result = validateCapped(rows);
        Map<Integer, List<String>> errors = result.errors();
        if (errors.isEmpty()) {
            return;
        }
        StringBuilder message = new StringBuilder("Excel 数据校验失败：");
        errors.forEach((rowNum, rowErrors) ->
                message.append("\nExcel 第").append(rowNum).append("行：").append(String.join("；", rowErrors)));
        if (result.truncated()) {
            message.append("\n（每份文件最多列出 ").append(maxErrorRows).append(" 行的错误，修正后重新导入即可看到后续问题）");
        }
        throw new ExcelImportException(message.toString());
    }

    /**
     * 动态列的错误提示里要带上"是哪一列"（那个动态列的表头名），否则用户只知道有个字段没填
     */
    private String headOf(ExcelDynamicColumnAble dynamicColumn) {
        String headField = dynamicColumn.getDynamicColumnFieldName().get("head");
        Object head = FastFieldSetter.getFieldValue(dynamicColumn, headField);
        return Objects.toString(head, "");
    }
}