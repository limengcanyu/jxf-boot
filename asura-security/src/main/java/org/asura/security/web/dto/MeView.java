package org.asura.security.web.dto;

import java.util.List;

/**
 * 当前身份。前端用它决定显示哪些菜单，不依赖解码本地令牌。
 */
public record MeView(String username, List<String> roles) {
}