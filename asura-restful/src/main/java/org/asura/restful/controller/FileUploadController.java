package org.asura.restful.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 文件上传示例。
 *
 * <p>原实现有两类问题：一是 {@code e.printStackTrace()} 把异常打到 stdout、丢了日志框架（容器里查不到）；
 * 二是文件名直接用 {@code file.getOriginalFilename()} 拼路径，客户端传 {@code ../../etc/passwd}
 * 就能写到目录外。现在统一走 {@link #safeName(String)} 清洗，并且落盘用 {@code resolve} 之后再校验
 * 结果仍在根目录内。
 */
@RestController
public class FileUploadController {

    private static final Logger log = LoggerFactory.getLogger(FileUploadController.class);

    private final Path uploadRoot;

    public FileUploadController(@Value("${file.upload-dir:${java.io.tmpdir}/asura-uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    /** 单文件上传。 */
    @PostMapping("/upload")
    public ResponseEntity<String> uploadFile(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body("请选择要上传的文件");
        }
        try {
            String storedName = store(file);
            return ResponseEntity.ok("文件上传成功，文件名: " + storedName);
        } catch (IOException e) {
            log.error("文件上传失败，原始文件名={}", file.getOriginalFilename(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("文件上传失败");
        }
    }

    /** 多文件上传，部分失败返回 207。 */
    @PostMapping("/upload-multiple")
    public ResponseEntity<Map<String, Object>> uploadMultipleFiles(@RequestParam("files") MultipartFile[] files) {
        if (files == null || files.length == 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "请选择要上传的文件"));
        }

        List<String> uploadedFiles = new ArrayList<>();
        List<String> failedFiles = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file.isEmpty()) {
                failedFiles.add(file.getOriginalFilename());
                continue;
            }
            try {
                uploadedFiles.add(store(file));
            } catch (IOException e) {
                log.error("文件上传失败，原始文件名={}", file.getOriginalFilename(), e);
                failedFiles.add(file.getOriginalFilename());
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("uploadedFiles", uploadedFiles);
        response.put("failedFiles", failedFiles);
        return failedFiles.isEmpty()
                ? ResponseEntity.ok(response)
                : ResponseEntity.status(HttpStatus.MULTI_STATUS).body(response);
    }

    /**
     * 落盘并返回实际存储名。
     *
     * @throws IOException 目录创建或写文件失败
     */
    String store(MultipartFile file) throws IOException {
        Files.createDirectories(uploadRoot);
        Path target = resolveTarget(UUID.randomUUID() + "_" + safeName(file.getOriginalFilename()));
        file.transferTo(target);
        return target.getFileName().toString();
    }

    /**
     * 把存储名解析成上传根目录下的绝对路径，并校验结果没有跑出根目录。
     *
     * <p>{@code safeName} 已经去掉了目录成分，但这里仍然再校验一次：文件名里出现符号链接、
     * 或将来有人放宽了 {@code safeName}，都不该直接写到根目录外。
     *
     * @throws IllegalArgumentException 解析结果落在根目录之外
     */
    Path resolveTarget(String storedName) {
        Path target = uploadRoot.resolve(storedName).normalize();
        if (!target.startsWith(uploadRoot)) {
            throw new IllegalArgumentException("非法文件名: " + storedName);
        }
        return target;
    }

    /**
     * 只保留文件名本身，去掉任何目录成分和控制字符，防止路径穿越。
     */
    static String safeName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "unnamed";
        }
        // 不能只靠 Paths.get().getFileName()：在 Linux/macOS 上 '\\' 不是分隔符，
        // 客户端传来 Windows 路径时整串会被当成一个文件名
        String name = originalFilename;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[*?\"<>|\\p{Cntrl}]", "_").trim();
        // 入口已经排除 null 与全空白，替换只会得到下划线，trim 后不可能为空；
        // 这里只需挡掉 "." 与 ".." 这种"指代目录本身"的名字
        return ".".equals(name) || "..".equals(name) ? "unnamed" : name;
    }
}
