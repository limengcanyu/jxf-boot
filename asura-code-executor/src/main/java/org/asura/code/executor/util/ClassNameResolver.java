package org.asura.code.executor.util;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 类名解析器
 */
@Component
public class ClassNameResolver {

    /**
     * 从文件名解析类名
     */
    public String resolveFromFileName(String fileName) {
        if (!StringUtils.hasText(fileName) || !fileName.endsWith(".java")) {
            throw new IllegalArgumentException("无效的Java文件名：" + fileName);
        }

        // 只传 ".java" 也能过 endsWith 检查，切出来是空类名，之后会去创建 ".java" 文件。
        // 这种输入要在解析阶段就拒掉。
        String className = fileName.substring(0, fileName.lastIndexOf("."));
        if (!StringUtils.hasText(className)) {
            throw new IllegalArgumentException("无效的Java文件名：" + fileName);
        }
        return className;
    }

    /**
     * 从源码解析类名。
     *
     * <p>不能拿正则去源码里捞第一处 {@code class X}：注释和字符串字面量里的
     * {@code // class Helper}、{@code "class Foo"} 一样会命中。命中的后果不是"类名不准"这么轻——
     * 源码会被写进以这个名字命名的文件，javac 随即报
     * {@code Helper.java:2: 错误: 类 T3 是公共的, 应在名为 T3.java 的文件中声明}，
     * 用户提交的是 {@code T3}，看到的却是 {@code Helper.java}。
     * 带 {@code // TODO 参考 class OrderService} 这类注释的源码几乎必然踩到。
     *
     * <p>用与 {@link org.asura.code.executor.core.JavaCodeValidator} 同一个解析器（JavaParser）取 AST：
     * 注释、字符串、文本块都不进 AST，只有真实的类型声明在。嵌套类要排除——它不是这个文件的主类型。
     */
    public String resolveClassName(String javaCode) {
        if (!StringUtils.hasText(javaCode)) {
            throw new IllegalArgumentException("源码不能为空");
        }

        ParseResult<CompilationUnit> parsed = new JavaParser().parse(javaCode);
        if (!parsed.isSuccessful()) {
            throw new IllegalArgumentException("源码有语法错误，无法确定类名");
        }
        // 只看顶层声明（getTypes），嵌套类天然排除；interface 也排除——
        // 它能编译通过，但 java 启动时会报"Main method not found"，不如在取类名时就说清楚。
        return parsed.getResult()
                .flatMap(unit -> unit.getTypes().stream()
                        .filter(ClassOrInterfaceDeclaration.class::isInstance)
                        .map(ClassOrInterfaceDeclaration.class::cast)
                        .filter(declaration -> !declaration.isInterface())
                        .map(ClassOrInterfaceDeclaration::getNameAsString)
                        .findFirst())
                .orElseThrow(() -> new IllegalArgumentException("无法从源码中解析类名"));
    }
}
