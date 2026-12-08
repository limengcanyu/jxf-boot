package org.asura.ddd.structure.user.infrastructure.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/** 用户表访问。只被本模块的仓储实现调用，不对外暴露。 */
public interface UserMapper extends BaseMapper<UserEntity> {
}
