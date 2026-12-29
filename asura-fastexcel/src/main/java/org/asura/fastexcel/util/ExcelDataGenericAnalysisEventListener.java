package org.asura.fastexcel.util;

import cn.idev.excel.context.AnalysisContext;
import cn.idev.excel.event.AnalysisEventListener;
import lombok.extern.slf4j.Slf4j;
import org.asura.fastexcel.exception.ExcelImportException;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnAble;
import org.asura.fastexcel.vo.ExcelFixedColumnAble;
import org.springframework.beans.BeanUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 把一行行单元格映射成"固定列 VO + 动态列 VO 列表"。
 *
 * <p>动态列的意思：表头里不属于固定列的那些列（比如"项目A-阶段1"、"项目A-阶段2"），
 * 每一列都要变成一条 {@code (head=列名, value=单元格值)} 的子记录，挂在当行的固定列下面。
 * 这样一张"宽表"就被拆成了"窄表 + 明细"，不用预先知道有多少个动态列。
 *
 * @param <T> 固定列 VO
 * @param <D> 动态列 VO
 */
@Slf4j
public class ExcelDataGenericAnalysisEventListener<T extends ExcelFixedColumnAble, D extends ExcelDynamicColumnAble>
        extends AnalysisEventListener<Map<Integer, String>> {

    /** 列索引 → 列名 */
    private final Map<Integer, String> columnIndexToHead = new HashMap<>();

    /** 配置里声明的固定列名 */
    private final Set<String> fixedColumnHeads;

    private final Map<String, String> headToIndexName;
    private final Map<String, Integer> indexNameToColumnIndex;
    private final Map<String, String> indexNameToHead;
    private final Map<String, String> fixedFieldNameToIndexName;

    /** 动态列关联固定列时用的映射（如 project → projectColumnIndex） */
    private final Map<String, String> dynamicFixedFieldNameToIndexName;

    /** 动态列自身的两个字段（head / value 对应哪个属性） */
    private final Map<String, String> dynamicHeadAndValueFields;

    private final List<ExcelDataVO<T, D>> resultList;

    private final Class<? extends ExcelFixedColumnAble> fixedColumnClass;
    private final Class<? extends ExcelDynamicColumnAble> dynamicColumnClass;

    /** 动态列的列索引，按表头顺序 */
    private final List<Integer> dynamicColumnIndexes = new ArrayList<>();

    /** 表头为空的列。不当动态列（否则明细的列名是空串，等于没名字），但记下来：这些列有数据就报错 */
    private final List<Integer> blankHeadColumnIndexes = new ArrayList<>();

    private final int maxRows;

    public ExcelDataGenericAnalysisEventListener(List<ExcelDataVO<T, D>> resultList,
                                                 T fixedColumnSample,
                                                 D dynamicColumnSample,
                                                 int maxRows) {
        this.resultList = resultList;
        this.maxRows = maxRows;

        this.headToIndexName = fixedColumnSample.getHeadToIndexName();
        this.fixedColumnHeads = new HashSet<>(headToIndexName.keySet());
        this.indexNameToColumnIndex = fixedColumnSample.getIndexNameToIndexValue();
        this.indexNameToHead = fixedColumnSample.getIndexNameToHead();
        this.fixedFieldNameToIndexName = fixedColumnSample.getFieldNameToIndexName();

        this.dynamicFixedFieldNameToIndexName = dynamicColumnSample.getFixedColumnFieldNameToIndexName();
        this.dynamicHeadAndValueFields = dynamicColumnSample.getDynamicColumnFieldName();

        this.fixedColumnClass = fixedColumnSample.getClass();
        this.dynamicColumnClass = dynamicColumnSample.getClass();
    }

    @Override
    public void invokeHeadMap(Map<Integer, String> headMap, AnalysisContext context) {
        if (headMap.isEmpty()) {
            // 非 xlsx/xls 内容（比如把 txt 改名成 .xlsx）FastExcel 未必抛异常，可能安静地读成空表；
            // 这时报"缺少全部固定列"会把用户引到错误的排查方向。
            throw new ExcelImportException(
                    "Excel 第一个 sheet 的第 1 行没有表头：文件可能是空的，或者不是有效的 xlsx/xls");
        }
        headMap.forEach((index, cellData) -> {
            String columnName = cellData == null ? "" : cellData.trim();
            columnIndexToHead.put(index, columnName);

            if (columnName.isEmpty()) {
                blankHeadColumnIndexes.add(index);
            } else if (fixedColumnHeads.contains(columnName)) {
                indexNameToColumnIndex.put(headToIndexName.get(columnName), index);
            } else {
                dynamicColumnIndexes.add(index);
            }
        });

        validateFixedColumns();
    }

    /**
     * 配置里声明的固定列必须全部出现在表头里，缺一个就直接拒掉整份文件
     */
    private void validateFixedColumns() {
        List<String> missing = new ArrayList<>();
        indexNameToColumnIndex.forEach((indexName, columnIndex) -> {
            if (columnIndex == -1) {
                missing.add(indexNameToHead.get(indexName));
            }
        });
        if (!missing.isEmpty()) {
            throw new ExcelImportException("Excel 缺少必填固定列：" + String.join("、", missing));
        }
    }

    @Override
    public void invoke(Map<Integer, String> rowData, AnalysisContext context) {
        if (rowData.isEmpty() || isAllCellEmpty(rowData)) {
            return;
        }
        if (resultList.size() >= maxRows) {
            throw new ExcelImportException("数据行超过上限 " + maxRows + " 行，请拆分后分批导入");
        }

        int rowNum = context.readRowHolder().getRowIndex() + 1;
        rejectBlankHeadWithData(rowData, rowNum);
        rejectCellsOutsideHead(rowData, rowNum);

        @SuppressWarnings("unchecked")
        T fixedVo = (T) BeanUtils.instantiateClass(fixedColumnClass);
        fixedFieldNameToIndexName.forEach((fieldName, indexName) -> {
            String value = getCellValue(rowData, indexNameToColumnIndex, indexName);
            try {
                FastFieldSetter.setFieldValue(fixedVo, fieldName, value);
            } catch (IllegalArgumentException e) {
                // 单靠"字段 serialNumber 的值 [1.0] 不是整数"没法定位：得告诉用户是第几行、哪一列
                throw new ExcelImportException("Excel 第" + rowNum + "行 [" + indexNameToHead.get(indexName)
                        + "] 列：" + e.getMessage(), e);
            }
        });

        List<D> dynamicColumns = new ArrayList<>();
        String headField = dynamicHeadAndValueFields.get("head");
        String valueField = dynamicHeadAndValueFields.get("value");

        for (Integer columnIndex : dynamicColumnIndexes) {
            String columnName = columnIndexToHead.get(columnIndex);
            String columnValue = getCellValue(rowData, columnIndex);
            // 空单元格不生成动态列记录，否则每一行都会挂一串 null 明细
            if (!StringUtils.hasText(columnValue)) {
                continue;
            }

            @SuppressWarnings("unchecked")
            D dynamicVo = (D) BeanUtils.instantiateClass(dynamicColumnClass);
            dynamicFixedFieldNameToIndexName.forEach((fieldName, indexName) ->
                    FastFieldSetter.setFieldValue(dynamicVo, fieldName,
                            getCellValue(rowData, indexNameToColumnIndex, indexName)));
            FastFieldSetter.setFieldValue(dynamicVo, headField, columnName);
            FastFieldSetter.setFieldValue(dynamicVo, valueField, columnValue);

            dynamicColumns.add(dynamicVo);
        }

        ExcelDataVO<T, D> row = new ExcelDataVO<>();
        row.setFixedColumn(fixedVo);
        row.setDynamicColumns(dynamicColumns);
        // readRowHolder 的 rowIndex 从 0 起算、表头占 0，直接用它当行号会让提示比 Excel 少 1 行：
        // 报"第 1 行"，用户去 Excel 第 1 行看到的是表头。存成 Excel 里看得见的行号。
        row.setRowNum(rowNum);
        resultList.add(row);
    }

    @Override
    public void doAfterAllAnalysed(AnalysisContext context) {
        // 原来这里把整份解析结果 pretty-print 到日志里，一份几万行的表就是几十 MB 日志。
        // 数据已经通过接口返回给调用方了，日志只留规模。
        log.debug("Excel 解析完成，有效数据 {} 行", resultList.size());
    }

    @Override
    public void onException(Exception exception, AnalysisContext context) throws Exception {
        log.warn("Excel 解析异常，第 {} 行：{}", context.readRowHolder().getRowIndex() + 1, exception.getMessage());
        throw exception;
    }

    /**
     * 表头为空的列不允许有数据：这种列既不是固定列也不是动态列，值只能被静默丢掉，
     * 或者生成一条"列名是空串"的明细（用户在提示里看到 {@code 动态列[]}，根本不知道改哪一列）。
     */
    private void rejectBlankHeadWithData(Map<Integer, String> rowData, int rowNum) {
        for (Integer columnIndex : blankHeadColumnIndexes) {
            String value = getCellValue(rowData, columnIndex);
            if (StringUtils.hasText(value)) {
                throw new ExcelImportException("Excel 第" + rowNum + "行 第" + (columnIndex + 1)
                        + "列：表头为空但这一格有数据 [" + value + "]，请补上表头或删掉该列");
            }
        }
    }

    /**
     * 表头范围之外的格子不允许有数据。
     *
     * <p>表头只有 5 列、数据行多出第 6 列（表格右侧被追加过一列但表头没补）：这一格既不是固定列
     * 也不是动态列，取值时根本不会被读到——不做检查就<b>安静消失</b>，用户看到"导入成功 20 行"，
     * 实际少了一整个零件号的数量。它和"表头为空但有数据"是同一类问题，口径也要一致：报错，不丢。</p>
     */
    private void rejectCellsOutsideHead(Map<Integer, String> rowData, int rowNum) {
        for (Map.Entry<Integer, String> cell : rowData.entrySet()) {
            Integer columnIndex = cell.getKey();
            if (!isOutsideHead(columnIndex, columnIndexToHead)) {
                continue;
            }
            if (StringUtils.hasText(cell.getValue())) {
                throw new ExcelImportException("Excel 第" + rowNum + "行 第" + (columnIndex + 1)
                        + "列：表头里没有这一列（表头共 " + columnIndexToHead.size() + " 列），这一格的数据 ["
                        + cell.getValue() + "] 不会被导入，请补上表头或删掉该列");
            }
        }
    }

    /**
     * 这一格算不算"表头范围之外"。
     *
     * <p>列号为 {@code null} 的格子不算越界：它不是"表头里没有"，而是"没有列号"。
     * 这个判断必须放在拼报错文案之前——{@code columnIndex + 1} 在 null 上会 NPE，
     * 越界检查会变成 500 而不是一条能读懂的行列提示。手工构造 {@code rowData} 才会出现这种键，
     * 所以单独抽出来让单测钉住。</p>
     */
    static boolean isOutsideHead(Integer columnIndex, Map<Integer, String> headByIndex) {
        return columnIndex != null && !headByIndex.containsKey(columnIndex);
    }

    private boolean isAllCellEmpty(Map<Integer, String> rowData) {
        return rowData.values().stream().allMatch(value -> value == null || value.isBlank());
    }

    private String getCellValue(Map<Integer, String> rowData, int columnIndex) {
        return Optional.ofNullable(rowData.get(columnIndex)).map(String::trim).orElse("");
    }

    private String getCellValue(Map<Integer, String> rowData,
                                Map<String, Integer> indexToColumn,
                                String indexName) {
        Integer columnIndex = indexToColumn.get(indexName);
        return columnIndex == null ? "" : getCellValue(rowData, columnIndex);
    }

    /** 供测试与调用方查看"这份表头认出了哪些动态列" */
    public Map<Integer, String> getDynamicColumnHeads() {
        Map<Integer, String> heads = new LinkedHashMap<>();
        dynamicColumnIndexes.forEach(index -> heads.put(index, columnIndexToHead.get(index)));
        return heads;
    }
}