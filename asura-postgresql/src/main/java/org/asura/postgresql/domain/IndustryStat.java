package org.asura.postgresql.domain;

import java.math.BigDecimal;

/**
 * 按行业聚合的统计结果，由 XML 里的 group by 查询返回。
 *
 * @param industry     行业
 * @param companyCount 公司数
 * @param avgSalary    平均薪酬预算（PostgreSQL 的 avg(numeric) 返回 numeric，不会丢精度）
 * @param totalBudget  薪酬预算合计
 */
public record IndustryStat(String industry, Long companyCount, BigDecimal avgSalary, BigDecimal totalBudget) {
}