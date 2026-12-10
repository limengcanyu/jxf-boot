package org.asura.neo4j.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Actor} 关系集合的纯单元测试，不启动 Spring、不连数据库。
 *
 * <p>`addCity` / `addActor` / `addDirector` 的写法是"null 才 new 一个 HashSet"，
 * 有几处容易写错的点值得钉住：首次调用要能初始化集合、重复加入不应产生重复关系、
 * 三个方向的关系各自独立互不覆盖。
 */
class ActorRelationshipsTest {

    @Test
    void firstAddInitializesEachCollectionIndependently() {
        Actor actor = new Actor("章子怡", "1979");
        actor.addCity(new City("上海", "1"));

        assertEquals(1, actor.getCities().size());
        assertTrue(actor.getActors() == null, "加城市不应顺带初始化电影集合");

        actor.addActor(new Movie("罗曼蒂克消亡史", "2016"));
        assertEquals(1, actor.getActors().size());
        assertTrue(actor.getDirectors() == null, "加参演作品不应初始化导演集合");
    }

    @Test
    void duplicateRelationIsDeduplicatedByHashSet() {
        Actor actor = new Actor("章子怡", "1979");
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");

        actor.addActor(movie);
        actor.addActor(movie);

        assertEquals(1, actor.getActors().size(), "同一部电影加两次只应留一条关系");
    }

    @Test
    void sameMovieCanBeBothActedAndDirected() {
        Actor actor = new Actor("程耳", "1970");
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");

        actor.addActor(movie);
        actor.addDirector(movie);

        assertEquals(1, actor.getActors().size());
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
}
