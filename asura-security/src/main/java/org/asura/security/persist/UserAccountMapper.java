package org.asura.security.persist;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface UserAccountMapper extends BaseMapper<UserAccount> {

    @Select("SELECT id, username, password, email, full_name, enabled FROM users WHERE username = #{username}")
    UserAccount findByUsername(@Param("username") String username);

    @Select("""
            SELECT r.name
              FROM roles r
              JOIN user_roles ur ON ur.role_id = r.id
             WHERE ur.user_id = #{userId}
             ORDER BY r.name
            """)
    List<String> findRoleNames(@Param("userId") Long userId);

    /**
     * 按角色名建立关联：角色 id 用子查询取，避免把 magic number 写进代码。
     *
     * @return 影响行数；0 表示角色不存在
     */
    @Insert("""
            INSERT INTO user_roles (user_id, role_id)
            SELECT #{userId}, id FROM roles WHERE name = #{roleName}
            """)
    int insertRoleByName(@Param("userId") Long userId, @Param("roleName") String roleName);

    @Update("UPDATE users SET enabled = #{enabled} WHERE username = #{username}")
    int updateEnabled(@Param("username") String username, @Param("enabled") boolean enabled);

    @Select("SELECT COUNT(1) FROM users WHERE username = #{username}")
    int countByUsername(@Param("username") String username);

    /** 列表页不取密码列：连查询都不给机会。 */
    @Select("SELECT id, username, email, full_name, enabled FROM users ORDER BY username")
    List<UserAccount> findAll();
}