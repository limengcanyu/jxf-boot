package org.asura.flaw.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 黑名单过滤的真实行为——每一条都是这个模块存在的原因。
 *
 * <p>{@code SQLInjectionUtils} 把 "and" / "or" / "=" / "%" 当关键字删掉，看着像防护，
 * 实际上：①只认小写，大写直接漏；②引号和注释符完全不处理；③正常单词被误伤。
 * 这组用例把这些"失效点"钉住，防止有人以为它真的防住了。</p>
 */
class SQLInjectionUtilsTest {

    @Test
    @DisplayName("类可实例化（只有静态方法，但工具类仍有隐式构造器）")
    void isInstantiable() {
        assertThat(new SQLInjectionUtils()).isNotNull();
    }

    @Test
    @DisplayName("小写 or 被删掉，所以这条确实拦住了")
    void lowerCaseOrIsStripped() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("1 or 1=1")).isEqualTo("1  11");
    }

    @Test
    @DisplayName("大写 OR 原样保留——过滤完全失效")
    void upperCaseOrSurvives() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("1 OR 1=1")).isEqualTo("1 OR 11");
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("1 AND 1=1")).isEqualTo("1 AND 11");
    }

    @Test
    @DisplayName("引号与注释符不在黑名单里，经典注入原样通过")
    void quotesAndCommentsPassThrough() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("admin' --")).isEqualTo("admin' --");
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("a'or'b")).isEqualTo("a''b");
    }

    @Test
    @DisplayName("误伤正常数据：单词里含 and 被切断")
    void manglesInnocentWords() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("sand")).isEqualTo("s");
    }

    @Test
    @DisplayName("LIKE 通配符被吃掉，用户搜 100% 反而搜不到")
    void stripsLikeWildcard() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("100%")).isEqualTo("100");
    }

    @Test
    @DisplayName("重复替换会级联吃掉内容")
    void repeatedTokensCollapse() {
        assertThat(SQLInjectionUtils.replaceIllegalCharacter("oror")).isEmpty();
    }
}
