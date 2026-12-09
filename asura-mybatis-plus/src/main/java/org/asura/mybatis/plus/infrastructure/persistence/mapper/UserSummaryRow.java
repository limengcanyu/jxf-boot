package org.asura.mybatis.plus.infrastructure.persistence.mapper;

/**
 * 联表查询的投影行。
 * <p>
 * 不叫 VO/Response：它不是对外契约，只是 XML 结果集的落点，转换后就不再出现在上层。
 */
public class UserSummaryRow {

    private Long id;
    private String username;
    private Integer age;
    private Long addressCount;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    public Long getAddressCount() {
        return addressCount;
    }

    public void setAddressCount(Long addressCount) {
        this.addressCount = addressCount;
    }
}
