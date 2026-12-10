package org.asura.monitor.dto;

/**
 * 公司信息。
 *
 * @param recordId    记录 ID
 * @param companyId   公司编号
 * @param companyName 公司名称
 */
public record CompanyInfoDTO(Long recordId, String companyId, String companyName) {
}
