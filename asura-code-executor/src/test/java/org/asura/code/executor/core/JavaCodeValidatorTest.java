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
}
