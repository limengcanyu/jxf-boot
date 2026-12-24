package org.asura.neo4j;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import java.util.List;
import org.asura.neo4j.repository.ActorRepository;
import org.asura.neo4j.repository.CityRepository;
import org.asura.neo4j.repository.MovieRepository;
import org.asura.neo4j.repository.Node1Repository;
import org.asura.neo4j.repository.Node2Repository;
import org.asura.neo4j.repository.Node3Repository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 启动类上的三项注解不是装饰：它们决定 Repository 能不能成为 bean。
 *
 * <p>原实现的 {@code @EnableNeo4jRepositories} 写的是作者旧项目的包名
 * {@code com.spring.boot.*}，实体和 Repository 一个都没扫到，于是 {@code CityRepository}
 * 永远注入失败——症状是启动就报 "No qualifying bean"，而注解本身"看起来完全正常"。
 * 所以这里断言 basePackages 真的覆盖了 repository 包，并且六个接口都在扫描范围内。
 */
@DisplayName("AsuraNeo4jApplication：注解与扫描范围")
class AsuraNeo4jApplicationTest {

    private static final String REPOSITORY_PACKAGE = "org.asura.neo4j.repository";

    @Test
    @DisplayName("@EnableNeo4jRepositories 扫描的就是本模块的 repository 包")
    void repositoriesAreScanned() {
        EnableNeo4jRepositories annotation = AsuraNeo4jApplication.class
                .getAnnotation(EnableNeo4jRepositories.class);

        assertThat(annotation).as("缺这个注解 Repository 不会成为 bean").isNotNull();
        assertThat(annotation.basePackages()).containsExactly(REPOSITORY_PACKAGE);
        assertThat(annotation.basePackageClasses()).isEmpty();
    }

    @Test
    @DisplayName("六个 Repository 都在扫描包下，且都继承了 Spring Data 的 Repository")
    void allRepositoriesAreWithinScope() {
        List<Class<?>> repositories = List.of(
                ActorRepository.class, CityRepository.class, MovieRepository.class,
                Node1Repository.class, Node2Repository.class, Node3Repository.class);

        assertThat(repositories).allSatisfy(repository -> {
            assertThat(repository.getPackageName()).isEqualTo(REPOSITORY_PACKAGE);
            assertThat(Repository.class).isAssignableFrom(repository);
        });
    }

    @Test
    @DisplayName("启动类同时开启事务管理与自动配置")
    void applicationAnnotations() {
        assertThat(AsuraNeo4jApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraNeo4jApplication.class.getAnnotation(EnableTransactionManagement.class)).isNotNull();
    }

    @Test
    @DisplayName("启动类可被实例化：Spring Boot 把主类当配置类创建实例")
    void instantiable() throws Exception {
        assertThat(AsuraNeo4jApplication.class.getDeclaredConstructor().newInstance()).isNotNull();
    }

    @Test
    @DisplayName("实体包与 repository 包都在主类的子包下，组件扫描才扫得到")
    void entitiesAndRepositoriesShareRootPackage() {
        assertThat(AsuraNeo4jApplication.class.getPackageName()).isEqualTo("org.asura.neo4j");
        assertThat(org.asura.neo4j.entity.Actor.class.getPackageName()).startsWith("org.asura.neo4j");
        assertThat(REPOSITORY_PACKAGE).startsWith("org.asura.neo4j");
    }

    @Test
    @DisplayName("main 只做一件事：把主类与 args 原样交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        // 不真的启动：这个模块的上下文要连 Neo4j。用 mockStatic 把 run 拦下来，
        // 断言"交给谁、传了什么"——写错成别的类（老代码里很常见，从别的模块复制过来）
        // 时，启动参数还在、日志也正常，现象是"配置项不生效"，排查成本极高。
        String[] args = {"--spring.profiles.active=dev"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraNeo4jApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraNeo4jApplication.class), same(args)));
        }
    }
}