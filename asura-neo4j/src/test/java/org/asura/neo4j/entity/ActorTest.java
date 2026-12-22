package org.asura.neo4j.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Actor} 的字段与相等语义。
 *
 * <p>{@code @Data} 生成的 {@code equals}/{@code hashCode} 把三个关系集合也算进去了，
 * 这一点在 Neo4j 里很关键：同一个演员被两次读出来时，如果关系集合不同就不相等，
 * 去重、断言都会失效。这里把"哪些字段参与相等"钉死。
 */
@DisplayName("Actor：字段与相等语义")
class ActorTest {

    @Test
    @DisplayName("两个构造器都能建对象，id 由 @GeneratedValue 回填、默认是 null")
    void constructors() {
        Actor empty = new Actor();
        Actor actor = new Actor("章子怡", "1979");

        assertThat(empty.getId()).isNull();
        assertThat(empty.getCities()).isNull();
        assertThat(equationOf(actor)).isEqualTo("章子怡/1979/null");
        assertThat(actor.getId()).as("保存前没有 id").isNull();
    }

    @Test
    @DisplayName("setter 覆盖三个标量字段")
    void setters() {
        Actor actor = new Actor();

        actor.setId(7L);
        actor.setName("程耳");
        actor.setBorn("1970");

        assertThat(actor.getId()).isEqualTo(7L);
        assertThat(actor.getName()).isEqualTo("程耳");
        assertThat(actor.getBorn()).isEqualTo("1970");
    }

    @Test
    @DisplayName("相等只看 name + born：关系集合与 id 都不参与")
    void equalityUsesBusinessKeyOnly() {
        Actor left = new Actor("章子怡", "1979");
        Actor right = new Actor("章子怡", "1979");

        assertThat(left).isEqualTo(right).hasSameHashCodeAs(right);

        right.setId(42L);
        right.addCity(new City("上海", "1"));

        assertThat(left).as("id 和关系集合都不参与相等，否则读回来的同一演员会判不相等")
                .isEqualTo(right)
                .hasSameHashCodeAs(right);
        assertThat(left).isNotEqualTo(new Actor("章子怡", "1980")).isNotEqualTo(new Actor("巩俐", "1979"));
    }

    @Test
    @DisplayName("id 回填后 hashCode 不变：否则 HashSet 里的元素会「失踪」")
    void hashCodeSurvivesIdAssignment() {
        City shanghai = new City("上海", "1");
        Actor actor = new Actor("章子怡", "1979");
        actor.addCity(shanghai);

        assertThat(actor.getCities()).contains(shanghai);

        shanghai.setId(7L);

        assertThat(shanghai).hasSameHashCodeAs(new City("上海", "1"));
        assertThat(actor.getCities()).as("保存时 id 被回填，集合仍应找得到同一个城市").contains(shanghai);
    }

    @Test
    @DisplayName("toString 带出名字，日志里能认出是哪个演员")
    void toStringContainsName() {
        assertThat(new Actor("章子怡", "1979").toString()).contains("章子怡");
    }

    @Test
    @DisplayName("addCity 首次调用才建集合，重复加入不产生重复关系")
    void addCityInitialisesLazily() {
        Actor actor = new Actor("章子怡", "1979");
        City shanghai = new City("上海", "1");

        actor.addCity(shanghai);
        actor.addCity(shanghai);

        assertThat(actor.getCities()).containsExactly(shanghai);
        assertThat(actor.getMovies()).as("加城市不应顺带初始化电影集合").isNull();
    }

    @Test
    @DisplayName("集合已被外部赋值时直接复用，不再新建")
    void reusesExistingCollection() {
        Actor actor = new Actor("章子怡", "1979");
        City beijing = new City("北京", "2");
        actor.setCities(new java.util.HashSet<>(Set.of(beijing)));

        actor.addCity(new City("上海", "1"));

        assertThat(actor.getCities()).hasSize(2);
    }

    private static String equationOf(Actor actor) {
        return actor.getName() + "/" + actor.getBorn() + "/" + actor.getId();
    }
}