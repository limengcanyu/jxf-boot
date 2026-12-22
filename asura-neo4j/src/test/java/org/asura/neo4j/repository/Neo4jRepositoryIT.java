package org.asura.neo4j.repository;

import org.asura.neo4j.entity.Actor;
import org.asura.neo4j.entity.City;
import org.asura.neo4j.entity.Movie;
import org.asura.neo4j.entity.Node1;
import org.asura.neo4j.entity.Node2;
import org.asura.neo4j.entity.Node3;
import org.asura.test.container.AbstractNeo4jIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Neo4j 仓储的集成测试，跑在 Testcontainers 起的真实 Neo4j 5 上。
 *
 * <p>原来的 {@code AsuraNeo4JApplicationTests} 是一份手动调试脚本，四个问题：
 * <ul>
 *   <li>9 个方法互相依赖执行顺序（save → find → delete → relate → update），单独跑任何一个都会失败；</li>
 *   <li>查询里硬编码 {@code findById(25L)}、{@code deleteById(7L)}，依赖库里已有那几条数据；</li>
 *   <li>全部 {@code System.out.println}，唯一的"断言"是 Java 的 {@code assert} 关键字——
 *       而 surefire 默认不开 {@code -ea}，等于没有断言；</li>
 *   <li>连的是配置文件里写死的别人内网地址。</li>
 * </ul>
 * 现在每个用例自造数据、自清库、自带断言，跑在容器里，不依赖任何外部环境。
 */
@SpringBootTest
class Neo4jRepositoryIT extends AbstractNeo4jIntegrationTest {

    @Autowired
    private CityRepository cityRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private ActorRepository actorRepository;

    @Autowired
    private Node1Repository node1Repository;

    @Autowired
    private Node2Repository node2Repository;

    @Autowired
    private Node3Repository node3Repository;

    @Autowired
    private Neo4jClient neo4jClient;

    @BeforeEach
    void cleanGraph() {
        // 每个用例都从空图开始，避免用例之间通过共享库产生顺序依赖
        actorRepository.deleteAll();
        movieRepository.deleteAll();
        cityRepository.deleteAll();
        node1Repository.deleteAll();
        node2Repository.deleteAll();
        node3Repository.deleteAll();
    }

    @Test
    void assignsGeneratedIdOnSave() {
        City city = cityRepository.save(new City("shanghai", "1"));
        assertNotNull(city.getId(), "@GeneratedValue 应当回填 Neo4j 分配的 id");
        assertTrue(cityRepository.existsById(city.getId()));
    }

    @Test
    void findsCityByDerivedQuery() {
        City shanghai = cityRepository.save(new City("shanghai", "1"));
        cityRepository.save(new City("hangzhou", "5"));

        List<City> found = cityRepository.findAllByNameAndState("shanghai", "1");
        assertEquals(1, found.size(), "按 name + state 应当只查到一条");
        assertEquals(shanghai.getId(), found.getFirst().getId());
        assertTrue(cityRepository.findAllByNameAndState("shanghai", "9").isEmpty(),
                "state 不匹配时应当查不到");
    }

    @Test
    void persistsActorCityMovieGraphAcrossRelationshipTypes() {
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");
        City shanghai = new City("上海", "1");
        Actor zhang = new Actor("章子怡", "1979");
        zhang.addCity(shanghai);
        zhang.addMovie(movie);
        actorRepository.save(zhang);

        Movie foundMovie = movieRepository.findByTitle("罗曼蒂克消亡史");
        assertNotNull(foundMovie, "被 ACTED_IN 关系引用的电影应当一并落库");
        assertEquals("2016", foundMovie.getReleased());

        Actor foundActor = actorRepository.findAllByName("章子怡").getFirst();
        assertNotNull(foundActor);
        assertTrue(hasCity(foundActor, "上海"), "LIVED_IN（INCOMING 方向）关系应当能被读回");
        assertTrue(hasMovie(foundActor, "罗曼蒂克消亡史"), "ACTED_IN（OUTGOING 方向）关系应当能被读回");
    }

    @Test
    void persistsThreeLevelNodeChain() {
        Node3 node3 = new Node3("node3Instance");
        Node2 node2a = new Node2("node2a");
        Node2 node2b = new Node2("node2b");
        node2a.addNode3(node3);
        node2b.addNode3(node3);

        Node1 node1 = new Node1("node1Instance");
        node1.addNode2(node2a);
        node1.addNode2(node2b);
        node1Repository.save(node1);

        Node1 loaded = node1Repository.findByName("node1Instance").orElseThrow();
        assertEquals(2, loaded.getNode2s().size(), "一个 Node1 关联两个 Node2");
        Set<String> node2Names = loaded.getNode2s().stream().map(Node2::getName).collect(Collectors.toSet());
        assertEquals(Set.of("node2a", "node2b"), node2Names);
        assertTrue(loaded.getNode2s().stream()
                        .allMatch(n2 -> n2.getNode3s() != null && n2.getNode3s().size() == 1),
                "每个 Node2 都应当挂到同一个 Node3 上");
    }

    @Test
    void updateRenamesNodeAndOldNameDisappears() {
        Node1 node1 = node1Repository.save(new Node1("旧名称"));

        Node1 loaded = node1Repository.findByName("旧名称").orElseThrow();
        loaded.setName("新名称");
        node1Repository.save(loaded);

        assertTrue(node1Repository.findByName("新名称").isPresent(), "改名后新名称应当查得到");
        assertFalse(node1Repository.findByName("旧名称").isPresent(), "旧名称应当查不到");
        assertEquals(1, node1Repository.count(), "更新不应产生第二个节点");
    }

    @Test
    void deleteAllEmptiesTheGraph() {
        cityRepository.save(new City("shanghai", "1"));
        cityRepository.save(new City("hangzhou", "5"));
        assertEquals(2, cityRepository.count());

        cityRepository.deleteAll();
        assertEquals(0, cityRepository.count(), "deleteAll 之后应当一个节点都不剩");
    }

    @Test
    void actorRelationshipPointsFromActorToCityAndMovie() {
        Actor actor = new Actor("章子怡", "1979");
        actor.addCity(new City("上海", "1"));
        actor.addMovie(new Movie("罗曼蒂克消亡史", "2016"));
        actorRepository.save(actor);

        assertEquals(1, count("MATCH (:Actor)-[:LIVED_IN]->(:City) RETURN count(*)"),
                "LIVED_IN 必须从演员指向城市");
        assertEquals(0, count("MATCH (:City)-[:LIVED_IN]->(:Actor) RETURN count(*)"),
                "反向不应存在：INCOMING 会把关系存成 (city)-[:LIVED_IN]->(actor)");
        assertEquals(1, count("MATCH (:Actor)-[:ACTED_IN]->(:Movie) RETURN count(*)"));
    }

    @Test
    void sameNameActorsAreBothReturned() {
        actorRepository.save(new Actor("章子怡", "1979"));
        actorRepository.save(new Actor("章子怡", "1990"));

        List<Actor> actors = actorRepository.findAllByName("章子怡");
        assertEquals(2, actors.size(), "重名演员是两个节点，不能因为查询返回单值就抛异常");
        assertEquals(Set.of("1979", "1990"),
                actors.stream().map(Actor::getBorn).collect(Collectors.toSet()));
    }

    @Test
    void deletingActorRemovesOnlyRelationsNotTargetNodes() {
        Actor actor = new Actor("章子怡", "1979");
        actor.addCity(new City("上海", "1"));
        actor.addMovie(new Movie("罗曼蒂克消亡史", "2016"));
        actorRepository.save(actor);

        actorRepository.deleteAll();

        assertEquals(0, count("MATCH (a:Actor) RETURN count(a)"), "演员节点被删除");
        assertEquals(0, count("MATCH ()-[r:LIVED_IN]->() RETURN count(r)"), "关系随节点一起删除");
        assertEquals(1, count("MATCH (c:City) RETURN count(c)"), "城市是被引用的主数据，不应被级联删除");
        assertEquals(1, count("MATCH (m:Movie) RETURN count(m)"), "电影同理");
    }

    private long count(String cypher) {
        return neo4jClient.query(cypher).fetchAs(Long.class).one().orElseThrow();
    }

    private boolean hasCity(Actor actor, String cityName) {
        return actor.getCities() != null && actor.getCities().stream()
                .map(City::getName)
                .anyMatch(cityName::equals);
    }

    private boolean hasMovie(Actor actor, String title) {
        return actor.getMovies() != null && actor.getMovies().stream()
                .map(Movie::getTitle)
                .anyMatch(title::equals);
    }
}
