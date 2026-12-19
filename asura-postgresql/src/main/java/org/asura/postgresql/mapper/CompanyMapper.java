package org.asura.postgresql.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.metadata.IPage;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.asura.postgresql.domain.Company;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.asura.postgresql.domain.IndustryStat;

/**
 * {@link BaseMapper} 已经提供了单表 CRUD；下面三个是 BaseMapper 覆盖不到的场景。
 */
public interface CompanyMapper extends BaseMapper<Company> {

    /**
     * 自定义 SQL + 分页：SQL 写在 {@code mapper/CompanyMapper.xml}。
     *
     * <p>注意自定义 SQL 不会自动追加逻辑删除条件，{@code deleted = false} 必须自己写。</p>
     */
    IPage<Company> selectPageByIndustry(IPage<Company> page,
                                        @Param("industry") String industry,
                                        @Param("keyword") String keyword);

    /** 分组聚合统计。 */
    List<IndustryStat> statsByIndustry();

    /** jsonb 字段查询：{@code address ->> 'city'} 走表达式索引。 */
    long countByCity(@Param("city") String city);

    /**
     * 幂等导入：靠唯一索引 + {@code ON CONFLICT DO NOTHING}，重复执行不报错也不产生脏数据。
     *
     * <p>{@code @InterceptorIgnore(tenantLine = "true")} 是因为 PostgreSQL 的
     * {@code ON CONFLICT} 语法经租户插件改写后容易失效，这里改为 SQL 里显式指定 tenant_id。</p>
     *
     * @return 实际插入的行数；冲突时为 0
     */
    @InterceptorIgnore(tenantLine = "true")
    int insertIgnoreOnConflict(Company company);
}