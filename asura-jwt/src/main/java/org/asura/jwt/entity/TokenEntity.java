package org.asura.jwt.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 令牌里承载的业务身份。
 *
 * <p>只有 {@code userId} 是必须的：没有主体的令牌无法定位用户，验签通过也做不了任何授权判定。
 * 其余三个字段允许为空，但要清楚它们的语义——<b>为 null 时对应的 claim 不会出现在令牌里</b>
 * （jjwt 的 {@code claim(name, null)} 是"删除该 claim"，不是"写一个 null 进去"），
 * 读回来就是 {@code null}，不会报错。多租户系统里 {@code tenantId} 是权限边界，缺了它
 * 下游按租户过滤会退化成"看不到任何数据"或者"看到所有租户"，所以要么全给、要么在业务层显式处理。
 *
 * @author rock.jiang
 * Date 2020/01/03 15:59
 */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Data
public class TokenEntity {
    private String tenantId;
    private String companyId;
    private String userId;
    private String loginUUID;

    /**
     * 签发前的必填校验，只拦 {@code userId}。
     *
     * @return 自身，便于链式调用
     * @throws IllegalArgumentException {@code userId} 为空
     */
    public TokenEntity requireUserId() {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId 不能为空：没有主体的令牌验签能过，但做不了任何授权判定");
        }
        return this;
    }
}