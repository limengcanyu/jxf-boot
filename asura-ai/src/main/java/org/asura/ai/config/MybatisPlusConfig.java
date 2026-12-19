package org.asura.ai.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 插件配置。
 *
 * <p>没有这个 bean 时 {@code BaseMapper#selectPage} 是个"假分页"：SQL 里不会拼 {@code LIMIT}，
 * 它把整表查出来再塞进 {@code Page}，所以 {@code total} 永远是 0、分页参数形同虚设，
 * 而且没有任何报错——数据少的时候完全看不出来，等表大了才发现每次"取 20 条"都在全表扫。
 * {@code AdminController} 的用户/日志列表就吃过这个亏。
 *
 * <p>只装分页，不装 {@code BlockAttackInnerInterceptor}：这个模块确实有全表删除
 * （{@code ConversationService#deleteAllConversations}），装上会把它拦下来。
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 分页插件。
     * @return MyBatis-Plus 拦截器链
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}