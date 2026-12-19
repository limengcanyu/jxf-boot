package org.asura.mybatis.plus.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserSummaryRow;

/**
 * 用户 Mapper。
 * <p>
 * 常规增删改查由 {@link BaseMapper} 提供；联表统计写在 {@code resources/mapper/UserMapper.xml} 里，
 * 因为 MP 的 Wrapper 表达不了 {@code LEFT JOIN + GROUP BY + COUNT}。
 * 分页只要把 {@code IPage} 放在第一个参数，插件就会自动拼 LIMIT 并回填 total。
 */
public interface UserMapper extends BaseMapper<UserEntity> {

    IPage<UserSummaryRow> selectSummaryPage(IPage<UserSummaryRow> page, @Param("keyword") String keyword);
}
