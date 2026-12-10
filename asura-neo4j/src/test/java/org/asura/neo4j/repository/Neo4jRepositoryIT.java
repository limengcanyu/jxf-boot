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

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

        City found = cityRepository.findOneByNameAndState("shanghai", "1");
        assertNotNull(found, "按 name + state 应当能查到");
        assertEquals(shanghai.getId(), found.getId());
        assertNull(cityRepository.findOneByNameAndState("shanghai", "9"), "state 不匹配时应当查不到");
    }

    @Test
    void persistsActorCityMovieGraphAcrossRelationshipTypes() {
        Movie movie = new Movie("罗曼蒂克消亡史", "2016");
        City shanghai = new City("上海", "1");
        Actor zhang = new Actor("章子怡", "1979");
        zhang.addCity(shanghai);
        zhang.addActor(movie);
        actorRepository.save(zhang);

        Movie foundMovie = movieRepository.findByTitle("罗曼蒂克消亡史");
        assertNotNull(foundMovie, "被 ACTED_IN 关系引用的电影应当一并落库");
        assertEquals("2016", foundMovie.getReleased());

        Actor foundActor = actorRepository.findByName("章子怡");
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

    private boolean hasCity(Actor actor, String cityName) {
        return actor.getCities() != null && actor.getCities().stream()
                .map(City::getName)
                .anyMatch(cityName::equals);
    }

    private boolean hasMovie(Actor actor, String title) {
        return actor.getActors() != null && actor.getActors().stream()
                .map(Movie::getTitle)
                .anyMatch(title::equals);
    }
}
