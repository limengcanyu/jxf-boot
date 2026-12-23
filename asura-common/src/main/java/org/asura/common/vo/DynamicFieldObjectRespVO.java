package org.asura.common.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 动态列对象：固定三列（项目 / 阶段 / 标识）+ 一组按零件号展开的动态列。
 *
 * <p>三个静态方法是导出表格时用的纯函数，不持有状态：{@link #getDynamicFieldList} 取动态列，
 * {@link #getHead} 拼表头，{@link #getData} 拼数据行。三者在 {@code null} / 空输入下都返回空集合，
 * 不抛 {@code NullPointerException}。</p>
 */
@Data
public class DynamicFieldObjectRespVO {

    private String project;

    private String stage;

    private String identifier;

    private List<DynamicFieldObjectQuantityRespVO> biwSysVehicleBomQuantityList;

    /**
     * 取出所有行里出现过的零件号，去重并按字典序排序。
     *
     * @param rows 数据行，可为 {@code null}
     * @return 动态列名，返回值可修改；无数据时为空列表
     */
    public static List<String> getDynamicFieldList(List<DynamicFieldObjectRespVO> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(DynamicFieldObjectRespVO::getBiwSysVehicleBomQuantityList)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .map(DynamicFieldObjectQuantityRespVO::getBodyNumber)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 拼表头：前三列固定，之后按传入顺序追加动态列。
     *
     * <p>列名是 {@code null} 的给一个空表头而不是 {@code List.of(null)}——后者直接 NPE，
     * 整张表都导不出来；{@link #getData} 对同一个 {@code null} 列名是照常落空值的，
     * 两个方法对同一种输入不能一个有反应一个崩。</p>
     *
     * @param dynamicFieldList 动态列名，可为 {@code null}；元素可为 {@code null}
     * @return 表头，每个元素是一列
     */
    public static List<List<String>> getHead(List<String> dynamicFieldList) {
        List<List<String>> head = new ArrayList<>();
        head.add(List.of("项目"));
        head.add(List.of("阶段"));
        head.add(List.of("标识"));
        if (dynamicFieldList != null) {
            dynamicFieldList.forEach(column -> head.add(List.of(column == null ? "" : column)));
        }
        return head;
    }

    /**
     * 拼数据行，列顺序与 {@code dynamicFieldList} 一致；某行缺的零件号填空串。
     *
     * <p>同一行里出现重复零件号时先到先得，后面的忽略。</p>
     *
     * @param dynamicFieldList 动态列名，可为 {@code null}
     * @param rows             数据行，可为 {@code null}
     * @return 数据行；无数据时为空列表
     */
    public static List<List<Object>> getData(List<String> dynamicFieldList, List<DynamicFieldObjectRespVO> rows) {
        List<List<Object>> rowList = new ArrayList<>();
        if (rows == null || rows.isEmpty()) {
            return rowList;
        }
        List<String> columns = dynamicFieldList == null ? List.of() : dynamicFieldList;

        for (DynamicFieldObjectRespVO row : rows) {
            if (row == null) {
                continue;
            }
            Map<String, DynamicFieldObjectQuantityRespVO> quantityByBodyNumber =
                    Optional.ofNullable(row.getBiwSysVehicleBomQuantityList())
                            .orElseGet(List::of)
                            .stream()
                            .filter(Objects::nonNull)
                            .filter(quantity -> quantity.getBodyNumber() != null)
                            .collect(Collectors.toMap(
                                    DynamicFieldObjectQuantityRespVO::getBodyNumber,
                                    quantity -> quantity,
                                    (existing, ignored) -> existing,
                                    LinkedHashMap::new));

            List<Object> line = new ArrayList<>();
            line.add(row.getProject());
            line.add(row.getStage());
            line.add(row.getIdentifier());

            for (String column : columns) {
                DynamicFieldObjectQuantityRespVO quantity = quantityByBodyNumber.get(column);
                line.add(quantity == null || quantity.getQuantity() == null ? "" : quantity.getQuantity());
            }
            rowList.add(line);
        }
        return rowList;
    }

}