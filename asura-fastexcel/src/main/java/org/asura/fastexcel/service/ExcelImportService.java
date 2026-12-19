package org.asura.fastexcel.service;

import cn.idev.excel.FastExcelFactory;
import org.asura.fastexcel.config.FastExcelProperties;
import org.asura.fastexcel.util.ExcelDataGenericAnalysisEventListener;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.asura.fastexcel.vo.OrderExcelDynamicColumnVO;
import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 把 Excel 读成 VO。
 *
 * <p>原来这段逻辑散在 {@code DynamicExcelReaderUtil} 的静态方法和 controller 里各写一遍，
 * 参数、sheet 名、表头行号全靠复制粘贴保持一致。现在收拢成一处，读法只有一份。
 */
@Service
public class ExcelImportService {

    /** 只读第一个 sheet。用索引而不是名字：不同模板给 sheet 起的名字不一样 */
    private static final int SHEET_NO = 0;

    /** 表头占第一行 */
    private static final int HEAD_ROW_NUMBER = 1;

    private final FastExcelProperties properties;

    public ExcelImportService(FastExcelProperties properties) {
        this.properties = properties;
    }

    /**
     * 通用动态列模板：固定列 项目/阶段/标识/备注，其余列当动态列
     */
    public List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> importDynamic(MultipartFile file)
            throws IOException {
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = new ArrayList<>();
        read(file, new ExcelDataGenericAnalysisEventListener<>(
                rows, new ExcelFixedColumnVO(), new ExcelDynamicColumnVO(), properties.maxRows()));
        return rows;
    }

    /**
     * 全配置 BOM 模板：固定列 9 个，其余列按"样车编号"展开成动态列
     */
    public List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> importBom(MultipartFile file)
            throws IOException {
        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> rows = new ArrayList<>();
        read(file, new ExcelDataGenericAnalysisEventListener<>(
                rows, new OrderExcelFixedColumnVO(), new OrderExcelDynamicColumnVO(), properties.maxRows()));
        return rows;
    }

    private void read(MultipartFile file, ExcelDataGenericAnalysisEventListener<?, ?> listener) throws IOException {
        // 流由 FastExcel 自己关；这里用 try-with-resources 保证异常路径也不漏
        try (InputStream in = file.getInputStream()) {
            FastExcelFactory.read(in, listener)
                    .sheet(SHEET_NO)
                    .headRowNumber(HEAD_ROW_NUMBER)
                    .doRead();
        }
    }
}