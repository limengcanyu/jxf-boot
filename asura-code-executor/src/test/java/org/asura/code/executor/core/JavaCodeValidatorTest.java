package org.asura.code.executor.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("JavaCodeValidator：源码黑名单")
class JavaCodeValidatorTest {

    private final JavaCodeValidator validator = new JavaCodeValidator();

    @Test
    @DisplayName("干净的源码不报问题")
    void allowCleanSource() {
        String source = """
                public class Hello {
                    public static void main(String[] args) {
                        System.out.println("hi");
                    }
                }
                """;
        assertThat(validator.validate(source)).isEmpty();
    }

    @Test
    @DisplayName("System.exit 被拦")
    void blockSystemExit() {
        List<String> problems = validator.validate(
                "public class A { void m() { System.exit(0); } }");
        assertThat(problems).hasSize(1).first().asString().contains("System.exit");
    }

    @Test
    @DisplayName("Runtime.getRuntime 被拦")
    void blockRuntime() {
        assertThat(validator.validate(
                "public class A { void m() throws Exception { Runtime.getRuntime().exec(\"ls\"); } }"))
                .anySatisfy(p -> assertThat(p).contains("Runtime"));
    }

    @Test
    @DisplayName("Files.write 被拦")
    void blockFileWrite() {
        assertThat(validator.validate("""
                import java.nio.file.*;
                public class A {
                    void m(Path p) throws Exception { Files.write(p, new byte[0]); }
                }
                """))
                .anySatisfy(p -> assertThat(p).contains("Files.write"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"new Socket(\"127.0.0.1\", 80)", "new ProcessBuilder(\"ls\")", "new FileOutputStream(\"a.txt\")"})
    @DisplayName("危险类型被拦")
    void blockDangerousTypes(String expression) {
        String source = "public class A { void m() throws Exception { Object o = " + expression + "; } }";
        assertThat(validator.validate(source)).isNotEmpty();
    }

    @Test
    @DisplayName("语法错误只回一段位置信息，不带解析器堆栈")
    void syntaxErrorKeepsMessageShort() {
        List<String> problems = validator.validate("public class A { int x = ; }");
        assertThat(problems).hasSize(1);
        String message = problems.getFirst();
        assertThat(message).startsWith("语法错误：").contains("line 1");
        assertThat(message).doesNotContain("Problem stacktrace", "com.github.javaparser");
        assertThat(message.length()).isLessThanOrEqualTo(320);
    }

    @Test
    @DisplayName("多个违规项一起去重返回")
    void collectMultipleProblems() {
        List<String> problems = validator.validate("""
                public class A {
                    void m() throws Exception {
                        System.exit(1);
                        System.exit(2);
                        Runtime.getRuntime().exec("ls");
                    }
                }
                """);
        assertThat(problems).hasSize(2);
        assertThat(String.join("|", problems)).contains("System.exit").contains("Runtime");
    }

    @Test
    @DisplayName("全限定类型名也能识别：new java.io.FileOutputStream(...) 不能靠简名绕过")
    void blockFullyQualifiedType() {
        List<String> problems = validator.validate(
                "public class A { void m() throws Exception { Object o = new java.io.FileOutputStream(\"a.txt\"); } }");

        assertThat(problems).singleElement()
                .satisfies(p -> assertThat(p.toString()).contains("禁止使用类型").contains("FileOutputStream"));
    }

    @Test
    @DisplayName("创建不在黑名单里的对象不算违规：黑名单是白名单式的精确比对，不是「有 new 就报」")
    void ordinaryObjectCreationPasses() {
        assertThat(validator.validate("""
                public class A {
                    void m() {
                        StringBuilder sb = new StringBuilder();
                        sb.append(1);
                    }
                }
                """)).isEmpty();
    }

    @Test
    @DisplayName("嵌套在 new 参数里的危险类型也要拦住：对象创建节点必须继续往下走")
    void blockDangerousTypeNestedInsideCreation() {
        // `new ArrayList<>(new ProcessBuilder("ls"))`：外层 ArrayList 是干净的，
        // 只有继续 visit 进去才看得见里层的 ProcessBuilder。
        // ObjectCreationExpr 的 super.visit 一删，里层就再也访问不到，黑名单等于只剩一层深。
        assertThat(validator.validate("""
                public class A {
                    void m() {
                        Object o = new java.util.ArrayList<>(new ProcessBuilder("ls"));
                    }
                }
                """)).anySatisfy(problem -> assertThat(problem).contains("ProcessBuilder"));
    }

    @Test
    @DisplayName("解析器自己的期望列表太长时，消息截到 300 字并加省略号")
    void oversizedProblemIsTruncated() {
        // 400 个字符的标识符后面直接跟 = ;，JavaParser 会把整段非法 token 放进消息里
        List<String> problems = validator.validate("public class A { int " + "x".repeat(400) + " = ; }");

        assertThat(problems).hasSize(1);
        String message = problems.getFirst();
        assertThat(message).startsWith("语法错误：").endsWith("...");
        assertThat(message.length()).isEqualTo("语法错误：".length() + 300 + 3);
        assertThat(message).doesNotContain("Problem stacktrace");
    }

    @Test
    @DisplayName("空源码不算语法错误：空白由控制器在入口挡掉，这里只管语法")
    void emptySourceIsNotSyntaxError() {
        assertThat(validator.validate("")).isEmpty();
        assertThat(validator.validate("   ")).isEmpty();
    }

    @Test
    @DisplayName("全限定方法调用也能拦：java.nio.file.Files.write(...) 不能靠写全包名绕过")
    void blockFullyQualifiedMethodCall() {
        assertThat(validator.validate("""
                public class A {
                    void m(java.nio.file.Path p) throws Exception {
                        java.nio.file.Files.write(p, new byte[0]);
                    }
                }
                """)).anySatisfy(problem -> assertThat(problem).contains("Files.write"));
    }

    @Test
    @DisplayName("消息本来就短时不截断，原样带回（不能给每条错误都加省略号）")
    void shortProblemIsKeptAsIs() {
        // 这条的期望列表很短，裁掉解析器堆栈后只有几十个字
        List<String> problems = validator.validate("public class A { void m() { 1 2 3 4 5 6 7 8 9; } }");

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst()).startsWith("语法错误：").doesNotEndWith("...");
    }
}
