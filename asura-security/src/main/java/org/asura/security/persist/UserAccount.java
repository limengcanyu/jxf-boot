package org.asura.security.persist;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 用户表（{@code users}）的持久化对象。
 * <p>
 * 刻意不实现 {@code UserDetails}：持久化对象与认证主体分开，才能控制"哪些字段会流进 token、
 * 哪些字段会出现在日志里"。如果让它直接实现 {@code UserDetails}，{@code @Data} 生成的
 * {@code toString()} 会把密码哈希打进每一行访问日志。
 * <p>
 * {@code created_at} / {@code updated_at} 交给数据库默认值，不在对象上映射：插入时字段为 null，
 * MyBatis-Plus 默认的 {@code NOT_NULL} 策略会把它从 INSERT 里省掉，由 DDL 的 DEFAULT 生效。
 */
@TableName("users")
public class UserAccount {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    /** BCrypt 哈希，绝不参与序列化。 */
    private String password;

    private String email;

    @TableField("full_name")
    private String fullName;

    private boolean enabled;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}