package org.asura.code.executor.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ClassNameResolver：从文件名/源码里取类名")
class ClassNameResolverTest {

    private final ClassNameResolver resolver = new ClassNameResolver();

    @Test
    @DisplayName("文件名去后缀就是类名")
    void resolveFromFileName() {
        assertThat(resolver.resolveFromFileName("Hello.java")).isEqualTo("Hello");
    }

    @Test
    @DisplayName("名字里带点也只切最后一段")
    void resolveFromFileNameWithDots() {
        assertThat(resolver.resolveFromFileName("My.Hello.java")).isEqualTo("My.Hello");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Hello.txt", "Hello", ".java"})
    @DisplayName("非 .java 文件名直接拒绝")
    void rejectNonJavaFile(String fileName) {
        assertThatThrownBy(() -> resolver.resolveFromFileName(fileName))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("空文件名直接拒绝")
    void rejectBlankFileName(String fileName) {
        assertThatThrownBy(() -> resolver.resolveFromFileName(fileName))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无效");
    }

    @Test
    @DisplayName("从 public class 里取类名")
    void resolveClassName() {
        assertThat(resolver.resolveClassName("public class Foo { }")).isEqualTo("Foo");
    }

    @Test
    @DisplayName("带 package 的前缀不影响类名")
    void resolveClassNameWithPackage() {
        String source = """
                package org.asura.demo;

                public class Bar {
                    public static void main(String[] args) { }
                }
                """;
        assertThat(resolver.resolveClassName(source)).isEqualTo("Bar");
    }

    @Test
    @DisplayName("注释里的 class 不算")
    void ignoresClassInComment() {
        String source = """
                // class Helper 只是说明，真正的类在下面
                public class Real {
                    public static void main(String[] args) { }
                }
                """;
        assertThat(resolver.resolveClassName(source)).isEqualTo("Real");
    }

    @Test
    @DisplayName("字符串字面量里的 class 不算")
    void ignoresClassInStringLiteral() {
        String source = """
                public class Real {
                    public static void main(String[] args) {
                        System.out.println("class Fake");
                    }
                }
                """;
        assertThat(resolver.resolveClassName(source)).isEqualTo("Real");
    }

    @Test
    @DisplayName("嵌套类不算主类型")
    void ignoresNestedClass() {
        String source = """
                public class Outer {
                    static class Inner { }
                    public static void main(String[] args) { }
                }
                """;
        assertThat(resolver.resolveClassName(source)).isEqualTo("Outer");
    }

    @Test
    @DisplayName("语法错误直接报出来，不再去猜类名")
    void rejectsSyntaxError() {
        assertThatThrownBy(() -> resolver.resolveClassName("public class Broken { "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("语法错误");
    }

    @Test
    @DisplayName("没有 class 关键字就报错")
    void rejectSourceWithoutClass() {
        assertThatThrownBy(() -> resolver.resolveClassName("public interface X { }"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无法");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("空源码直接拒绝")
    void rejectBlankSource(String source) {
        assertThatThrownBy(() -> resolver.resolveClassName(source))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为空");
    }
}