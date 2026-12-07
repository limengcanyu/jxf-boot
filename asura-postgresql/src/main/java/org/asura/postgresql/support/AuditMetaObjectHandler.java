package org.asura.postgresql.support;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import java.time.OffsetDateTime;
import org.apache.ibatis.reflection.MetaObject;

/**
 * 自动填充：租户、创建时间、更新时间。
 *
 * <p>只对 MyBatis-Plus 自带的 insert/update 方法生效；自定义 XML 方法需要自己带上这些列
 * （本模块的 {@code insertIgnoreOnConflict} 就是手写 tenant_id）。</p>
 */
public class AuditMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        String tenantId = TenantContext.get();
        if (tenantId != null && !tenantId.isBlank()) {
            strictInsertFill(metaObject, "tenantId", String.class, tenantId);
        }
        OffsetDateTime now = OffsetDateTime.now();
        strictInsertFill(metaObject, "createdAt", OffsetDateTime.class, now);
        strictInsertFill(metaObject, "updatedAt", OffsetDateTime.class, now);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        strictUpdateFill(metaObject, "updatedAt", OffsetDateTime.class, OffsetDateTime.now());
    }
}