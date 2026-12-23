package org.asura.neo4j.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Movie} 与 {@link City} 的构造与字段。
 *
 * <p>两个类都刻意保留了无参构造器：Spring Data Neo4j 读节点时走的是无参构造 + setter，
 * 只留全参构造器会让 `findByTitle` 直接失败（这个错误在容器测试里才暴露，单测先拦住）。
 */
@DisplayName("Movie / City：构造与字段")
class MovieAndCityTest {

    @Test
    @DisplayName("Movie：无参构造 + setter 是 SDN 的读取路径")
    void movieNoArgConstructor() {
        Movie movie = new Movie();

        movie.setId(3L);
        movie.setTitle("罗曼蒂克消亡史");
        movie.setReleased("2016");

        assertThat(movie.getId()).isEqualTo(3L);
        assertThat(movie.getTitle()).isEqualTo("罗曼蒂克消亡史");
        assertThat(movie.getReleased()).isEqualTo("2016");
        assertThat(movie.toString()).contains("罗曼蒂克消亡史");
    }

    @Test
    @DisplayName("Movie：全参构造只填标题与年份，id 留给数据库")
    void movieAllArgsConstructor() {
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");

        assertThat(movie.getId()).isNull();
        assertThat(movie.getTitle()).isEqualTo("罗曼蒂克消亡史");
    }

    @Test
    @DisplayName("Movie：同标题同年份相等")
    void movieEquality() {
        assertThat(new Movie("罗曼蒂克消亡史", "2016"))
                .isEqualTo(new Movie("罗曼蒂克消亡史", "2016"))
                .hasSameHashCodeAs(new Movie("罗曼蒂克消亡史", "2016"));
    }

    @Test
    @DisplayName("City：无参构造是 SDN 读节点的入口，和 Movie 一样是 public")
    void cityNoArgConstructor() {
        City city = new City();

        city.setId(9L);
        city.setName("上海");
        city.setState("1");

        assertThat(city.getId()).isEqualTo(9L);
        assertThat(city.getName()).isEqualTo("上海");
        assertThat(city.getState()).isEqualTo("1");
    }

    @Test
    @DisplayName("City：name + state 一起构成业务唯一键，任一不同就不相等")
    void cityIdentity() {
        City shanghai = new City("上海", "1");

        assertThat(shanghai).isEqualTo(new City("上海", "1"));
        assertThat(shanghai).isNotEqualTo(new City("上海", "2"));
        assertThat(shanghai).isNotEqualTo(new City("杭州", "1"));
    }

    @Test
    @DisplayName("id 回填不改变城市与电影的相等性：HashSet 里不会丢元素")
    void idDoesNotAffectEquality() {
        City city = new City("上海", "1");
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");
        int cityHash = city.hashCode();
        int movieHash = movie.hashCode();

        city.setId(1L);
        movie.setId(2L);

        assertThat(city.hashCode()).isEqualTo(cityHash);
        assertThat(movie.hashCode()).isEqualTo(movieHash);
        assertThat(city).isEqualTo(new City("上海", "1"));
        assertThat(movie).isEqualTo(new Movie("罗曼蒂克消亡史", "2016"));
    }
}