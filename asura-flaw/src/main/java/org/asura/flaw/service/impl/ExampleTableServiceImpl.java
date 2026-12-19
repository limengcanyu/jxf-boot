package org.asura.flaw.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.asura.flaw.dao.entity.ExampleTable;
import org.asura.flaw.dao.mapper.ExampleTableMapper;
import org.asura.flaw.service.ExampleTableService;
import org.asura.flaw.utils.LikePatterns;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author rock.jiang
 * @since 2020-12-09
 */
@Slf4j
@Service
public class ExampleTableServiceImpl extends ServiceImpl<ExampleTableMapper, ExampleTable> implements ExampleTableService {

    /**
     * 用父类已经持有的 {@code baseMapper}，不再自己 {@code @Resource} 注入一份同样的 mapper。
     *
     * <p>入参先过 {@link LikePatterns#escape}：{@code #{}} 只保证"值不进 SQL 结构"，
     * 挡不住 {@code %} / {@code _} 被 LIKE 当成通配符——那是语法层之外的语义问题。
     */
    @Override
    public List<ExampleTable> getListByUserId(String userId) {
        return baseMapper.getListByUserId(LikePatterns.escape(userId));
    }

}
