package org.asura.mybatis.plus.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 插件装配与自动填充。
 * <p>
 * 这三条断言对应三个"删了也不报错、但线上会出事"的点：分页插件缺失 → 全表查询；
 * 乐观锁缺失 → 并发覆盖；填充器缺失 → {@code created_at} 落 null。方言也要钉死是 MySQL，
 * 写错方言时 LIMIT 可能还能跑，count 语句却会走另一套生成逻辑。
 */
class MybatisPlusConfigTest {

    private final MybatisPlusConfig config = new MybatisPlusConfig();

    @BeforeAll
    static void registerTableInfo() {
        // strictInsertFill 会去 TableInfo 缓存里查"这个字段是否声明了 fill"，
        // 不先注册就 NPE——这正是它只会在起过容器的场景下"碰巧能跑"的原因
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                UserEntity.class);
    }

    @Test
    void paginationUsesMysqlDialect() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor();

        assertThat(interceptor.getInterceptors())
                .hasAtLeastOneElementOfType(PaginationInnerInterceptor.class)
                .hasAtLeastOneElementOfType(OptimisticLockerInnerInterceptor.class)
                .hasAtLeastOneElementOfType(BlockAttackInnerInterceptor.class);

        PaginationInnerInterceptor pagination = interceptor.getInterceptors().stream()
                .filter(PaginationInnerInterceptor.class::isInstance)
                .map(PaginationInnerInterceptor.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(pagination.getDbType()).isEqualTo(DbType.MYSQL);
    }

    @Test
    void insertFillSetsBothTimestamps() {
        MetaObjectHandler handler = config.metaObjectHandler();
        UserEntity entity = new UserEntity();

        handler.insertFill(SystemMetaObject.forObject(entity));

        assertThat(entity.getCreatedAt()).isNotNull();
        assertThat(entity.getUpdatedAt()).isEqualTo(entity.getCreatedAt());
    }

    @Test
    void insertFillKeepsExplicitlyProvidedCreatedAt() {
        MetaObjectHandler handler = config.metaObjectHandler();
        UserEntity entity = new UserEntity();
        LocalDateTime provided = LocalDateTime.of(2020, 1, 1, 8, 0);
        entity.setCreatedAt(provided);

        handler.insertFill(SystemMetaObject.forObject(entity));

        assertThat(entity.getCreatedAt()).isEqualTo(provided);
        assertThat(entity.getUpdatedAt()).isNotNull();
    }

    @Test
    void updateFillOnlyFillsWhenAbsent() {
        MetaObjectHandler handler = config.metaObjectHandler();
        UserEntity blank = new UserEntity();
        handler.updateFill(SystemMetaObject.forObject(blank));
        assertThat(blank.getUpdatedAt()).isNotNull();

        // strict 填充只在字段为空时动手：实体从库里读回来时 updated_at 有值，
        // 这时以领域对象自己算的时间为准，不会被覆盖
        UserEntity loaded = new UserEntity();
        LocalDateTime persisted = LocalDateTime.of(2020, 1, 1, 8, 0);
        loaded.setUpdatedAt(persisted);
        handler.updateFill(SystemMetaObject.forObject(loaded));
        assertThat(loaded.getUpdatedAt()).isEqualTo(persisted);
    }
}