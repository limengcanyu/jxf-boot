package org.asura.log.util;

import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 这组测试盯的是一个真实事故：脱敏正则只换了 key、没换值，
 * 日志里出现 {@code password=***123456} —— 看起来脱敏了，密码是明文。
 */
class SensitiveDataUtilsTest {

	@Test
	@DisplayName("密码类参数的值整个抹掉，明文不能出现在结果里")
	void masksPasswordEntirely() {
		String actual = SensitiveDataUtils.desensitizeParams(Map.of("username", "zhang", "password", "P@ssw0rd123"));

		assertThat(actual).doesNotContain("P@ssw0rd123");
		assertThat(actual).contains("password=***");
		assertThat(actual).contains("username=zhang");
	}

	@Test
	@DisplayName("手机号、身份证、token 一样处理")
	void masksOtherSensitiveKeys() {
		Map<String, String> params = new HashMap<>();
		params.put("mobile", "13800138000");
		params.put("idcard", "110101199003078888");
		params.put("accessToken", "eyJhbGciOiJIUzI1NiJ9");
		params.put("name", "test");

		String actual = SensitiveDataUtils.desensitizeParams(params);

		assertThat(actual).doesNotContain("13800138000", "110101199003078888", "eyJhbGciOiJIUzI1NiJ9");
		assertThat(actual).contains("mobile=***", "idcard=***", "accessToken=***");
		assertThat(actual).contains("name=test");
	}

	@Test
	@DisplayName("key 大小写不敏感")
	void matchesKeyIgnoringCase() {
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of("PassWord", "secret1"))).isEqualTo("{PassWord=***}");
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of("MOBILE", "13800138000"))).isEqualTo("{MOBILE=***}");
	}

	@Test
	@DisplayName("顺序固定，同样的参数每次打印一致")
	void ordersParams() {
		Map<String, String> params = new HashMap<>();
		params.put("c", "3");
		params.put("a", "1");
		params.put("b", "2");

		assertThat(SensitiveDataUtils.desensitizeParams(params)).isEqualTo("{a=1, b=2, c=3}");
	}

	@Test
	@DisplayName("非敏感字段里的手机号做兜底掩码")
	void masksPhoneInNonSensitiveField() {
		String actual = SensitiveDataUtils.desensitizeParams(Map.of("remark", "联系电话 13800138000 随时打"));

		assertThat(actual).doesNotContain("13800138000");
		assertThat(actual).contains("138****8000");
	}

	@Test
	@DisplayName("空参数、null 值不炸")
	void handlesEmptyAndNull() {
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of())).isEqualTo("{}");
		assertThat(SensitiveDataUtils.desensitizeParams(null)).isEqualTo("{}");

		Map<String, String> withNull = new HashMap<>();
		withNull.put("password", null);
		assertThat(SensitiveDataUtils.desensitizeParams(withNull)).isEqualTo("{password=null}");
	}

	@Test
	@DisplayName("默认不信任 X-Forwarded-For——否则谁都能往日志里写任意 IP")
	void ignoresForwardedHeaderByDefault() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRemoteAddr()).thenReturn("10.1.2.3");
		when(request.getHeader("X-Forwarded-For")).thenReturn("9.9.9.9");

		assertThat(SensitiveDataUtils.getClientIp(request, false)).isEqualTo("10.1.2.3");
	}

	@Test
	@DisplayName("明确开启后才用 X-Forwarded-For，且只取第一个")
	void usesForwardedHeaderWhenTrusted() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRemoteAddr()).thenReturn("10.1.2.3");
		when(request.getHeader("X-Forwarded-For")).thenReturn(" 203.0.113.7 , 10.0.0.1");

		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("203.0.113.7");
	}

	@Test
	@DisplayName("自由文本兜底：身份证、邮箱一起盖掉")
	void masksIdCardAndEmailInFreeText() {
		String actual = SensitiveDataUtils.desensitize("证件 110101199003078888 邮箱 zhang.san@example.com");

		assertThat(actual).doesNotContain("110101199003078888", "zhang.san@example.com");
		assertThat(actual).contains("110101********8888");
		assertThat(actual).containsPattern("z\\*\\*\\*@example\\.com");
	}

	@Test
	@DisplayName("空白内容返回空串，不返回 null")
	void blankContentBecomesEmpty() {
		assertThat(SensitiveDataUtils.desensitize(null)).isEmpty();
		assertThat(SensitiveDataUtils.desensitize("   ")).isEmpty();
	}

	@Test
	@DisplayName("超长参数串截断到上限，单条日志不会被撑爆")
	void abbreviatesLongParams() {
		String actual = SensitiveDataUtils.desensitizeParams(Map.of("remark", "x".repeat(2000)));

		assertThat(actual.length()).isLessThanOrEqualTo(502);
		assertThat(actual).endsWith("...");
	}

	@Test
	@DisplayName("X-Forwarded-For 里塞非 IP 内容时不采用，退回 remoteAddr")
	void rejectsNonIpForwardedValue() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRemoteAddr()).thenReturn("10.1.2.3");
		when(request.getHeader("X-Forwarded-For")).thenReturn("admin\nFAKE-LOG-LINE");

		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("10.1.2.3");
	}

}
