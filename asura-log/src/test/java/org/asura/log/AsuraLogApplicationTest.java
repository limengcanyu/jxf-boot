package org.asura.log;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类的 {@code main} 用 mock 掉 {@code SpringApplication.run} 的方式覆盖：
 * 真跑会起 8155 端口并加载 actuator，单测没必要。
 */
class AsuraLogApplicationTest {

	@Test
	@DisplayName("main 把本模块启动类交给 SpringApplication.run")
	void mainDelegatesToSpringApplication() {
		try (MockedStatic<SpringApplication> springApplication = mockStatic(SpringApplication.class)) {
			assertThat(new AsuraLogApplication()).isNotNull();
			AsuraLogApplication.main(new String[] { "--server.port=0" });

			springApplication.verify(() -> SpringApplication.run(
					eq(AsuraLogApplication.class), any(String[].class)));
		}
	}

}