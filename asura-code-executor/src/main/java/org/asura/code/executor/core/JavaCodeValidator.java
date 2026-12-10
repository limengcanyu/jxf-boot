package org.asura.code.executor.core;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 源码过滤：拦掉最常见的那几种用法。
 *
 * <p><b>它挡不住恶意代码。</b>这是黑名单，反射、字符串拼接、字节码生成都能绕过。
 * 真正的隔离靠 {@link JavaSourceRunner} 的子进程 + 超时 + 内存上限，
 * 以及"默认不开启接口"这条部署边界。这里的作用是让误提交的代码早点拿到明确提示，
 * 而不是等到子进程把服务器上的文件删了才发现。
 *
 * <p>原实现有两个问题：配置项 {@code allow-keywords: false} / {@code deny-keywords: false}
 * 在 YAML 里是布尔字面量，绑到 {@code String} 之后变成字符串 {@code "false"}，
 * 于是任何含 {@code false} 的源码都会被拒；{@code allowKeywords} 从头到尾没人读。
 * 现在规则写在代码里，不再留"看起来能配其实配不对"的配置。
 */
@Component
public class JavaCodeValidator {

    /** 直接禁用的一批调用：进程退出、起子进程、写文件。 */
    private static final Set<String> FORBIDDEN_METHODS = Set.of(
            "System.exit",
            "Runtime.exec",
            "Runtime.getRuntime",
            "ProcessBuilder.start",
            "Files.write",
            "Files.writeString",
            "Files.delete",
            "Files.copy",
            "Files.move");

    /** 直接禁用的一批类型：文件写、网络、反射。 */
    private static final Set<String> FORBIDDEN_SIMPLE_TYPES = Set.of(
            "FileOutputStream",
            "FileWriter",
            "RandomAccessFile",
            "Socket",
            "URL",
            "HttpClient",
            "ProcessBuilder");

    /**
     * @return 违规项描述，空列表表示通过
     */
    public List<String> validate(String source) {
        List<String> problems = new ArrayList<>();

        ParseResult<CompilationUnit> parsed = new JavaParser().parse(source);
        if (!parsed.isSuccessful() || parsed.getResult().isEmpty()) {
            // Problem.getMessage() 后面跟着整条解析器堆栈，直接返回给调用方是一屏垃圾。
            // 只保留"第几行第几列 + 期望什么"这一段。
            String raw = parsed.getProblems().stream()
                    .findFirst()
                    .map(Object::toString)
                    .orElse("无法解析");
            int stackTrace = raw.indexOf("\nProblem stacktrace");
            if (stackTrace > 0) {
                raw = raw.substring(0, stackTrace);
            }
            problems.add("语法错误：" + (raw.length() > 300 ? raw.substring(0, 300) + "..." : raw));
            return problems;
        }

        Set<String> found = new LinkedHashSet<>();
        parsed.getResult().get().accept(new VoidVisitorAdapter<Void>() {
            @Override
            public void visit(MethodCallExpr call, Void arg) {
                String name = call.getScope()
                        .map(scope -> scope + "." + call.getNameAsString())
                        .orElseGet(call::getNameAsString);
                for (String forbidden : FORBIDDEN_METHODS) {
                    if (name.equals(forbidden) || name.endsWith("." + forbidden)) {
                        found.add("禁止调用 " + forbidden + "（实际出现：" + name + "）");
                    }
                }
                super.visit(call, arg);
            }

            @Override
            public void visit(ObjectCreationExpr creation, Void arg) {
                String type = creation.getTypeAsString();
                String simpleName = type.contains(".")
                        ? type.substring(type.lastIndexOf('.') + 1)
                        : type;
                if (FORBIDDEN_SIMPLE_TYPES.contains(simpleName)) {
                    found.add("禁止使用类型 " + type);
                }
                super.visit(creation, arg);
            }
        }, null);

        problems.addAll(found);
        return problems;
    }
}