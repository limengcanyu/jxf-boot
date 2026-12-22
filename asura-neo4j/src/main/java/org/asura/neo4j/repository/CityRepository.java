package org.asura.neo4j.repository;

import org.asura.neo4j.entity.City;
import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;

/**
 * 城市仓储。
 *
 * <p>{@code name + state} 不保证唯一（同名城市在数据源里很常见），因此按这两个字段查返回
 * {@code List}，而不是让 Spring Data 在结果多余一条时直接抛异常。
 */
public interface CityRepository extends Neo4jRepository<City, Long> {

    List<City> findAllByNameAndState(String name, String state);

}
