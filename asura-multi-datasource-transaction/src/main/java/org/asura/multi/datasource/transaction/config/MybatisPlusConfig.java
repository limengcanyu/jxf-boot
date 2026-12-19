package org.asura.multi.datasource.transaction.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 插件配置。
 *
 * <p>只启用真正被这个示例用到的两个插件：
 * <ul>
 *   <li>{@link PaginationInnerInterceptor}——分页；</li>
 *   <li>{@link OptimisticLockerInnerInterceptor}——配合实体上的 {@code @Version}。</li>
 * </ul>
 *
 * <p>原配置里还声明了 {@code TenantLineInnerInterceptor}、{@code IllegalSQLInnerInterceptor}、
 * {@code BlockAttackInnerInterceptor} 三个 {@code @Bean}，但 {@code mybatisPlusInterceptor()} 里
 * 对应的 {@code addInnerInterceptor} 全被注释掉了：bean 建出来却没人用，还容易让人误以为租户隔离已生效。
 * 更麻烦的是租户插件的 {@code ignoreTable()} 恒返回 {@code false}，而 {@code platform_salary_item}
 * 根本没有 {@code tenant_id} 列，一旦有人顺手打开注释，全部 SQL 立刻报 Unknown column。
 * 已删除；需要时按下方顺序显式加回：
 * 多租户/动态表名 → 分页/乐观锁 → SQL 规范/防全表更新删除，对 SQL 做单次改造的放前面。
 *
 * <p>{@code @MapperScan} 的包名原来写成作者旧项目包 {@code com.spring.boot.*}，扫描结果为空，
 * {@code PlatformSalaryItemMapper} 从未注册成 bean，启动必定报
 * {@code No qualifying bean of type PlatformSalaryItemMapper}。
 */
@MapperScan("org.asura.multi.datasource.transaction.dao.mapper")
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }
}
