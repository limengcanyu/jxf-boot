package org.asura.neo4j.repository;

import org.asura.neo4j.entity.Actor;
import org.springframework.data.repository.CrudRepository;

import java.util.List;

/**
 * 演员仓储。
 *
 * <p>按名字查必须返回 {@code List}：重名演员是常态（同名不同人），原来返回单个 {@link Actor}
 * 时，只要图里有第二条同名记录就会抛 {@code IncorrectResultSizeDataAccessException}，
 * 调用方拿到的是异常而不是"两个演员"。
 */
public interface ActorRepository extends CrudRepository<Actor, Long> {

    List<Actor> findAllByName(String name);

}
