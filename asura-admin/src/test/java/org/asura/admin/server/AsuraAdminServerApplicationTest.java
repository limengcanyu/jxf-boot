package org.asura.admin.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

import de.codecentric.boot.admin.server.config.EnableAdminServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 监控端启动类。
 *
 * <p>{@code main} 不是"一行话"：它必须给 {@link SpringApplication} 加上 {@code server} profile，
 * 否则 {@code application-server.yml}（端口 8158、只暴露 health/info）根本不生效，
 * 应用会用默认 8080 加上 {@code application.yml} 里的 client 配置跑起来——
 * 表现为"启动成功但没有控制台"。
 *
 * <p>所以这里用 {@code mockConstruction} 拦住 {@code new SpringApplication(...)}，
 * 验 profile 与 args 都传对了，而不是真起一个服务。
 */
class AsuraAdminServerApplicationTest {

	@Test
	@DisplayName("带 @EnableAdminServer 与 @SpringBootApplication——缺前者控制台页面全是 404")
	void declaresAnnotations() {
		assertThat(AsuraAdminServerApplication.class.getAnnotation(EnableAdminServer.class)).isNotNull();
		assertThat(AsuraAdminServerApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
	}

	@Test
	@DisplayName("main 固定加 server profile，并把 args 原样交给 SpringApplication")
	void mainSetsServerProfile() {
		String[] args = {"--server.port=0"};

		try (MockedConstruction<SpringApplication> construction =
					 mockConstruction(SpringApplication.class, (mock, context) -> {
							// 构造参数是可变参数 Class<?>[]，只装一个入口类：传错类会静默启动成一个"什么都没有"的应用
							assertThat(context.arguments()).hasSize(1);
							assertThat((Class<?>[]) context.arguments().getFirst()).containsExactly(AsuraAdminServerApplication.class);
						})) {
			AsuraAdminServerApplication.main(args);

			assertThat(construction.constructed()).hasSize(1);
			SpringApplication application = construction.constructed().getFirst();
			verify(application).setAdditionalProfiles("server");
			verify(application).run(same(args));
		}
	}
}