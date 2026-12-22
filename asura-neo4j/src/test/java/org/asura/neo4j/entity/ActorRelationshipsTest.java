package org.asura.neo4j.entity;

import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.schema.Relationship;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Actor} 关系集合的纯单元测试，不启动 Spring、不连数据库。
 *
 * <p>`addCity` / `addMovie` / `addDirector` 的写法是"null 才 new 一个 HashSet"，
 * 有几处容易写错的点值得钉住：首次调用要能初始化集合、重复加入不应产生重复关系、
 * 三个方向的关系各自独立互不覆盖。
 */
class ActorRelationshipsTest {

    @Test
    void firstAddInitializesEachCollectionIndependently() {
        Actor actor = new Actor("章子怡", "1979");
        actor.addCity(new City("上海", "1"));

        assertEquals(1, actor.getCities().size());
        assertTrue(actor.getMovies() == null, "加城市不应顺带初始化电影集合");

        actor.addMovie(new Movie("罗曼蒂克消亡史", "2016"));
        assertEquals(1, actor.getMovies().size());
        assertTrue(actor.getDirectors() == null, "加参演作品不应初始化导演集合");
    }

    @Test
    void duplicateRelationIsDeduplicatedByHashSet() {
        Actor actor = new Actor("章子怡", "1979");
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");

        actor.addMovie(movie);
        actor.addMovie(movie);

        assertEquals(1, actor.getMovies().size(), "同一部电影加两次只应留一条关系");
    }

    @Test
    void sameMovieCanBeBothActedAndDirected() {
        Actor actor = new Actor("程耳", "1970");
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");

        actor.addMovie(movie);
        actor.addDirector(movie);

        assertEquals(1, actor.getMovies().size());
        assertEquals(1, actor.getDirectors().size(), "ACTED_IN 与 DIRECTED 是两组独立关系");
    }

    @Test
    void sameCitySharedByTwoActorsIsOneNode() {
        City shanghai = new City("上海", "1");
        Actor first = new Actor("章子怡", "1979");
        Actor second = new Actor("李芳芳", "1976");

        first.addCity(shanghai);
        second.addCity(shanghai);

        assertEquals(first.getCities().iterator().next(), second.getCities().iterator().next(),
                "同一座城市被两个演员引用时应当是同一个节点对象");
    }

    @Test
    void addDirectorAppendsToExistingCollection() {
        Actor actor = new Actor("程耳", "1970");

        actor.addDirector(new Movie("罗曼蒂克消亡史", "2016"));
        actor.addDirector(new Movie("无名", "2023"));

        assertEquals(2, actor.getDirectors().size(), "已有集合时追加，不应重建覆盖");
    }

    @Test
    void everyRelationshipIsOutgoingFromActor() throws Exception {
        assertRelationship("cities", "LIVED_IN");
        assertRelationship("movies", "ACTED_IN");
        assertRelationship("directors", "DIRECTED");
    }

    private static void assertRelationship(String field, String type) throws Exception {
        Relationship relationship = Actor.class.getDeclaredField(field).getAnnotation(Relationship.class);
        assertEquals(type, relationship.type(), field + " 的关系类型");
        assertEquals(Relationship.Direction.OUTGOING, relationship.direction(),
                field + " 必须从演员指向目标：INCOMING 会存成 (city)-[:LIVED_IN]->(actor)");
    }
}
