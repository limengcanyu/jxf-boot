package org.asura.neo4j.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.neo4j.core.schema.GeneratedValue;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.util.HashSet;
import java.util.Set;

/**
 * 演员节点。
 *
 * <p>三个关系集合的语义统一从演员出发：{@code (actor)-[:LIVED_IN]->(city)}、
 * {@code (actor)-[:ACTED_IN]->(movie)}、{@code (actor)-[:DIRECTED]->(movie)}。
 *
 * <p>相等语义只看业务键 {@code name + born}，不看 {@code id} 和关系集合：Spring Data Neo4j
 * 保存时会把生成的 {@code id} 回填到对象上，若 {@code id} 参与 {@code hashCode}，元素在
 * {@code HashSet} 里的散列值就变了，保存之后 {@code cities.contains(city)} 会突然变成
 * {@code false}，`addCity` 于是重复挂同一条关系。
 */
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Node
public class Actor {

    @Id
    @GeneratedValue
    private Long id;

    @EqualsAndHashCode.Include
    private String name;

    @EqualsAndHashCode.Include
    private String born;

    public Actor() {
    }

    public Actor(String name, String born) {
        this.name = name;
        this.born = born;
    }

    @Relationship(type = "LIVED_IN", direction = Relationship.Direction.OUTGOING)
    private Set<City> cities;

    @Relationship(type = "ACTED_IN", direction = Relationship.Direction.OUTGOING)
    private Set<Movie> movies;

    @Relationship(type = "DIRECTED", direction = Relationship.Direction.OUTGOING)
    private Set<Movie> directors;

    public void addCity(City city) {
        if (cities == null) {
            cities = new HashSet<>();
        }
        cities.add(city);
    }

    public void addMovie(Movie movie) {
        if (movies == null) {
            movies = new HashSet<>();
        }
        movies.add(movie);
    }

    public void addDirector(Movie movie) {
        if (directors == null) {
            directors = new HashSet<>();
        }
        directors.add(movie);
    }

}