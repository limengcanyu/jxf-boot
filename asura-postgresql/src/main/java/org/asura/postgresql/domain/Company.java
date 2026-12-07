package org.asura.postgresql.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Data;
import org.asura.postgresql.converter.AddressTypeHandler;

/**
 * 公司。
 *
 * <p>几个刻意的选择：</p>
 * <ul>
 *   <li>{@code autoResultMap = true}：带 typeHandler 的字段要在查询时也能转换，
 *       必须让 MyBatis-Plus 生成 resultMap，否则 address 查出来是 null。</li>
 *   <li>金额用 {@link BigDecimal} + {@code numeric(14,2)}，不要用 double。</li>
 *   <li>时间用 {@link OffsetDateTime} 对应 {@code timestamptz}，库里带时区，跨时区不丢信息。</li>
 * </ul>
 */
@Data
@TableName(value = "company", autoResultMap = true)
public class Company {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 由 AuditMetaObjectHandler 从 TenantContext 填充，业务代码不要手写。 */
    @TableField(fill = FieldFill.INSERT)
    private String tenantId;

    private String name;

    private String industry;

    private BigDecimal salaryBudget;

    @TableField(typeHandler = AddressTypeHandler.class)
    private Address address;

    /** 乐观锁版本号，由 OptimisticLockerInnerInterceptor 维护。 */
    @Version
    private Integer version;

    /**
     * 逻辑删除标记：true 表示已删除，查询自动追加 {@code deleted = false}。
     *
     * <p>MyBatis-Plus 默认用 0/1 表示未删/已删，对 PostgreSQL 的 {@code boolean} 列会拼成
     * {@code deleted = 1} 直接报 "operator does not exist: boolean = integer"，必须显式指定值。</p>
     */
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
}