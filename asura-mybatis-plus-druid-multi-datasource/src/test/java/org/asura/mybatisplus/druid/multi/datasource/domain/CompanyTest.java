package org.asura.mybatisplus.druid.multi.datasource.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompanyTest {

    @Test
    @DisplayName("正常建公司")
    void createsCompany() {
        Company company = new Company(1L, "C001", "成都光影科技有限公司");

        assertThat(company.id()).isEqualTo(1L);
        assertThat(company.code()).isEqualTo("C001");
        assertThat(company.name()).isEqualTo("成都光影科技有限公司");
    }

    @Test
    @DisplayName("code 为空或空白直接拒绝")
    void rejectsBlankCode() {
        assertThatThrownBy(() -> new Company(1L, null, "名字"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("code");
        assertThatThrownBy(() -> new Company(1L, "  ", "名字"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("code");
    }

    @Test
    @DisplayName("name 为空或空白直接拒绝")
    void rejectsBlankName() {
        assertThatThrownBy(() -> new Company(1L, "C001", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> new Company(1L, "C001", ""))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
    }

}