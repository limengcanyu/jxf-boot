package org.asura.batch.domain.repository;

import java.util.List;

import org.asura.batch.domain.Person;

/**
 * 导入结果的查询契约。写入由 Spring Batch 的 ItemWriter 负责，这里只提供读。
 */
public interface PersonRepository {

    List<Person> findAll();

    long count();
}
