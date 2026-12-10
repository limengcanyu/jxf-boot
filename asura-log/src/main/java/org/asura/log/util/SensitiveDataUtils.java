package org.asura.log.util;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;

/**
 * 请求日志的脱敏与客户端 IP 解析。
 *
 * <p>这里踩过的坑值得记一笔：原来的做法是把参数 {@code Map.toString()} 成
 * {@code {password=123456, ...}}，再用正则 {@code (password|pwd|...)[:=].*?} 去替换。
 * 因为 {@code .*?} 是惰性的、后面的引号又是可选的，正则只吃到 {@code password=} 就停，
 * 替换成 {@code password=***}，真正的值 {@code 123456} 原样留在后面。
 * 实测日志是 {@code 参数:{password=***123456, ...}}——看起来脱敏了，密码是明文。
 *
 * <p>所以现在改成**按 key 判断、在拼接之前就把值换掉**，不再事后扫字符串。
 */
public final class SensitiveDataUtils {

	/** 命中这些 key 的参数，值整个换成 {@code ***}。 */
	private static final Set<String> SENSITIVE_KEYS = Set.of(
			"password", "passwd", "pwd", "secret", "token", "accesstoken", "refreshtoken",
			"mobile", "phone", "tel", "idcard", "idno", "cardno", "bankcard");

	private static final Pattern MOBILE = Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");

	private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)(\\d{6})\\d{8}(\\d{3}[\\dXx])(?!\\d)");

	private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+)");

	/** 参数串最长留这么多字符，避免一条日志几十 KB。 */
	private static final int MAX_LENGTH = 500;

	private SensitiveDataUtils() {
	}

	/**
	 * 把请求参数脱敏后拼成 {@code k=v, k=v}。
	 *
	 * <p>用 {@link TreeMap} 排序，保证同样的参数每次打印顺序一致，日志才好比对。
	 */
	public static String desensitizeParams(Map<String, String> params) {
		if (params == null || params.isEmpty()) {
			return "{}";
		}
		String joined = new TreeMap<>(params).entrySet().stream()
			.map(entry -> entry.getKey() + "=" + mask(entry.getKey(), entry.getValue()))
			.collect(Collectors.joining(", ", "{", "}"));
		return StringUtils.abbreviate(joined, MAX_LENGTH + 2);
	}

	/**
	 * 对一段自由文本做兜底脱敏（手机号、身份证、邮箱）。
	 *
	 * <p>只处理"值出现在意料之外的字段里"这种情况；已知的敏感 key 应该走
	 * {@link #desensitizeParams(Map)}。
	 */
	public static String desensitize(String content) {
		if (StringUtils.isBlank(content)) {
			return "";
		}
		String result = MOBILE.matcher(content).replaceAll("$1****$2");
		result = ID_CARD.matcher(result).replaceAll("$1********$2");
		result = EMAIL.matcher(result).replaceAll("$1***$2");
		return StringUtils.abbreviate(result, MAX_LENGTH);
	}

	/**
	 * 取客户端 IP。
	 *
	 * @param trustForwardedHeaders 是否信任 {@code X-Forwarded-For}。默认 false：
	 *   任何客户端都能伪造这个头，无条件信任等于允许别人往日志里写任意 IP。
	 *   只有在前面确实有自己的反向代理时才该打开。
	 */
	public static String getClientIp(HttpServletRequest request, boolean trustForwardedHeaders) {
		if (trustForwardedHeaders) {
			String forwarded = request.getHeader("X-Forwarded-For");
			if (StringUtils.isNotBlank(forwarded) && !"unknown".equalsIgnoreCase(forwarded)) {
				// 多级代理时最左边是真实客户端
				String first = forwarded.split(",")[0].trim();
				if (isSafeIpLiteral(first)) {
					return first;
				}
			}
		}
		return request.getRemoteAddr();
	}

	/** 只放行"看起来像 IP"的字符，防止把换行、空格之类塞进日志。 */
	private static boolean isSafeIpLiteral(String candidate) {
		return candidate.length() <= 45 && candidate.matches("[0-9a-fA-F.:\\[\\]]+");
	}

	private static String mask(String key, String value) {
		if (value == null) {
			return "null";
		}
		if (SENSITIVE_KEYS.contains(key.toLowerCase(Locale.ROOT))) {
			return "***";
		}
		return desensitize(value);
	}

}
