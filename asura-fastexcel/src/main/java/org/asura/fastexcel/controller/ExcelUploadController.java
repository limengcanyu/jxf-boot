package org.asura.fastexcel.controller;

import lombok.extern.slf4j.Slf4j;
import org.asura.fastexcel.dto.ImportResult;
import org.asura.fastexcel.exception.ExcelImportException;
import org.asura.fastexcel.service.ExcelImportService;
import org.asura.fastexcel.validator.GenericExcelDataValidator;
import org.asura.fastexcel.vo.ExcelDataVO;
import org.asura.fastexcel.vo.ExcelDynamicColumnAble;
import org.asura.fastexcel.vo.ExcelDynamicColumnVO;
import org.asura.fastexcel.vo.ExcelFixedColumnAble;
import org.asura.fastexcel.vo.ExcelFixedColumnVO;
import org.asura.fastexcel.vo.OrderExcelDynamicColumnVO;
import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Excel 导入：上传 → 解析（SAX 流式）→ JSR-380 校验 → 返回结构化结果。
 *
 * <p>整改前这个类里 4 个接口有 2 个是空壳（读到文件直接 {@code return badRequest("hello")}），
 * 剩下两个里的 {@code uploadFullConfigBom} 还有一段"模拟动态列校验错误"的调试代码——
 * 把每行的零件号置成 null 再校验，于是这个接口无论传什么文件都返回 400。
 * 另外成功时返回的是一段字符串，JSON 被拼在文本里。
 */
@Slf4j
@RestController
@RequestMapping("/api/excel")
public class ExcelUploadController {

    private final ExcelImportService importService;
    private final GenericExcelDataValidator validator;

    public ExcelUploadController(ExcelImportService importService, GenericExcelDataValidator validator) {
        this.importService = importService;
        this.validator = validator;
    }

    /** 通用动态列模板：固定列 项目/阶段/标识/备注，其余每一列展开成一条动态列明细 */
    @PostMapping("/uploadAndParseExcel")
    public ImportResult<ExcelFixedColumnVO, ExcelDynamicColumnVO> uploadAndParseExcel(
            @RequestParam("file") MultipartFile file) throws IOException {

        checkFile(file);
        List<ExcelDataVO<ExcelFixedColumnVO, ExcelDynamicColumnVO>> rows = importService.importDynamic(file);
        validator.validateAndThrow(rows);
        return toResult(file, rows);
    }

    /** 全配置 BOM 模板：9 个固定列，其余列（样车编号）按列展开成动态列明细 */
    @PostMapping("/uploadFullConfigBom")
    public ImportResult<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO> uploadFullConfigBom(
            @RequestParam("file") MultipartFile file) throws IOException {

        checkFile(file);
        List<ExcelDataVO<OrderExcelFixedColumnVO, OrderExcelDynamicColumnVO>> rows = importService.importBom(file);
        validator.validateAndThrow(rows);
        return toResult(file, rows);
    }

    /**
     * 上传前的基础校验。空文件、非 Excel 都在进解析器之前挡掉——
     * 让 FastExcel 去解析一个 500MB 的 xlsx，比直接拒绝慢得多
     */
    private void checkFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ExcelImportException("上传的文件不能为空");
        }
        String fileName = file.getOriginalFilename();
        if (fileName == null) {
            throw new ExcelImportException("上传的文件没有文件名");
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new ExcelImportException("仅支持 Excel 文件（.xls / .xlsx），收到的是：" + fileName);
        }
        log.debug("收到导入文件 {}，{} 字节", fileName, file.getSize());
    }

    private <T extends ExcelFixedColumnAble, D extends ExcelDynamicColumnAble>
    ImportResult<T, D> toResult(MultipartFile file, List<ExcelDataVO<T, D>> rows) {
        List<ImportResult.Row<T, D>> resultRows = new ArrayList<>(rows.size());
        rows.forEach(row -> resultRows.add(
                new ImportResult.Row<>(row.getRowNum(), row.getFixedColumn(), row.getDynamicColumns())));
        return new ImportResult<>(file.getOriginalFilename(), resultRows.size(), resultRows);
    }
}