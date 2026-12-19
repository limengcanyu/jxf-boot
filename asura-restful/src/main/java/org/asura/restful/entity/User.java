package org.asura.restful.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 用户实体（内存存储）。
 *
 * <p>改的是写法：原来 120 行手写 builder + getter + setter，去掉之后字段本身才是重点。
 * 保留可变（service 里要 {@code setNickname}/{@code setStatus}），所以不用 record。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    private String id;
    private String username;
    private String email;
    private String phone;
    /** 存的是 SHA-256 后的十六进制串，不存明文 */
    private String password;
    private String nickname;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
