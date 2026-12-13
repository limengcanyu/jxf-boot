package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.service.AddressService;
import org.asura.mybatis.plus.service.dto.CreateAddressCommand;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 地址接口挂在用户路径下，userId 从路径取而不是从请求体取——归属由 URL 保证，前端改不了。 */
@WebMvcTest(AddressController.class)
class AddressControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AddressService addressService;

    @Test
    void createUsesPathUserIdAndReturns201() throws Exception {
        when(addressService.add(eq(7L), any(CreateAddressCommand.class)))
                .thenReturn(address(11L, 7L));

        mvc.perform(post("/api/users/7/addresses").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"receiver":"张三","phone":"13800138000","detail":"文三路 100 号"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.userId").value(7));

        ArgumentCaptor<CreateAddressCommand> captor = ArgumentCaptor.forClass(CreateAddressCommand.class);
        verify(addressService).add(eq(7L), captor.capture());
        assertThat(captor.getValue().phone()).isEqualTo("13800138000");
    }

    @Test
    void invalidPhoneReturns400() throws Exception {
        mvc.perform(post("/api/users/7/addresses").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"receiver":"张三","phone":"abc","detail":"地址"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value("phone: 手机号应为 7~15 位数字"));
    }

    @Test
    void listReturnsAddressesOfThatUser() throws Exception {
        when(addressService.list(7L)).thenReturn(List.of(address(11L, 7L)));

        mvc.perform(get("/api/users/7/addresses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].receiver").value("张三"));
    }

    @Test
    void listForUnknownUserReturns404() throws Exception {
        when(addressService.list(404L)).thenThrow(new UserNotFoundException(404L));

        mvc.perform(get("/api/users/404/addresses"))
                .andExpect(status().isNotFound());
    }

    private static Address address(Long id, Long userId) {
        LocalDateTime now = LocalDateTime.of(2024, 5, 1, 10, 0);
        return Address.reconstruct(id, userId, "张三", "13800138000", "文三路 100 号", now, now);
    }
}