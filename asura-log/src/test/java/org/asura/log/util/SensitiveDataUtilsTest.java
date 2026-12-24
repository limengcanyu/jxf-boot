package org.asura.log.util;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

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

	@Test
	@DisplayName("key 的常见变体不能绕过脱敏：数组、嵌套属性、驼峰前后缀")
	void keyVariantsDoNotBypassMasking() {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("password", "plain-1");
		params.put("password[]", "plain-2");
		params.put("password[][]", "plain-3");
		params.put("password [ ]", "plain-4");
		params.put("user.password", "plain-5");
		params.put("loginPwd", "plain-6");
		params.put("userMobile", "13800138000");
		params.put("username", "zhang");
		params.put("name", "test");

		String actual = SensitiveDataUtils.desensitizeParams(params);

		// 修复前：password[] / password [ ] / user.password / loginPwd 四个变体全是明文
		assertThat(actual).doesNotContain("plain-1", "plain-2", "plain-3", "plain-4", "plain-5", "plain-6");
		assertThat(actual).doesNotContain("13800138000");
		// 不能误伤普通字段
		assertThat(actual).contains("username=zhang", "name=test");
	}

	@Test
	@DisplayName("以点开头的 key（.password）也要脱敏：最后一段的下标是 0，截断位置算错就漏")
	void leadingDotKeyDoesNotBypassMasking() {
		// normalizeKey 用 lastIndexOf('.') + 1 取最后一段。下标为 0 时 `+ 1` 写成 `- 1`、
		// 或 `>= 0` 写成 `> 0`，这一种写法下一整类 key 全部漏脱敏——真实报文里就有 `.password`
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of(".password", "plain-7")))
			.doesNotContain("plain-7")
			.contains(".password=***");
	}

	@Test
	@DisplayName("endsWith 判据的边界：含敏感词但不是敏感字段的 key 也一并盖掉（宁可多盖）")
	void sensitiveSuffixMatchesGreeting() {
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of("hotel", "beijing")))
				.as("tel 是敏感后缀，hotel 会被一并盖掉——方向必须偏向安全")
				.isEqualTo("{hotel=***}");
	}

	@Test
	@DisplayName("空参数名不当敏感字段处理，值仍走兜底掩码")
	void blankKeyIsNotSensitive() {
		assertThat(SensitiveDataUtils.desensitizeParams(Map.of("", "13800138000")))
				.as("空 key 归一化后为空，不该命中任何敏感词；手机号仍应被兜底盖掉")
				.isEqualTo("{=138****8000}");
	}

	@Test
	@DisplayName("X-Forwarded-For 是 unknown 或空白时不采用（nginx 的 $remote_addr 可能就是 unknown）")
	void unusableForwardedHeaderFallsBack() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("10.0.0.7");

		request.addHeader("X-Forwarded-For", "unknown");
		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("10.0.0.7");

		request.removeHeader("X-Forwarded-For");
		request.addHeader("X-Forwarded-For", "   ");
		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("10.0.0.7");

		request.removeHeader("X-Forwarded-For");
		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("10.0.0.7");
	}

	@Test
	@DisplayName("正好 45 字符的地址仍然采用：IPv6 最长就是 45，边界收紧一个字符就会错杀")
	void longestValidForwardedValueIsAccepted() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("10.0.0.9");
		String longest = "f".repeat(45);
		request.addHeader("X-Forwarded-For", longest);

		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo(longest);
	}

	@Test
	@DisplayName("超长的转发地址（>45 字符）不采用：IPv6 最长 45，再长就是有人在塞东西")
	void oversizedForwardedValueFallsBack() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("10.0.0.8");
		request.addHeader("X-Forwarded-For", "1".repeat(46));

		assertThat(SensitiveDataUtils.getClientIp(request, true)).isEqualTo("10.0.0.8");
	}

}
