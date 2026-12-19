package org.asura.mybatis.plus.web.dto;

import org.asura.mybatis.plus.domain.repository.UserRepository;

/** 联表统计的对外视图：地址数量直接给出来，前端不用再单独请求一次。 */
public record UserSummaryResponse(Long id, String username, int age, long addressCount) {

    public static UserSummaryResponse from(UserRepository.UserSummary summary) {
        return new UserSummaryResponse(summary.id(), summary.username(), summary.age(), summary.addressCount());
    }
}
