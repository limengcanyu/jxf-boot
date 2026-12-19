package org.asura.hutool.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口层契约。
 *
 * <p>重点在"传错了会怎样"：整改前非法手机号照样 200 并原样回显、非法日期直接 500、
 * 不认识的校验类型静默按手机号处理。这三种只有走完 Spring MVC 链路才看得出来。
 */
@SpringBootTest
@AutoConfigureMockMvc
class HutoolDemoControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("发号成功，前缀来自配置")
    void orderNo() throws Exception {
        mockMvc.perform(get("/api/hutool/order-no"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value(org.hamcrest.Matchers.startsWith("SO")));
    }

    @Test
    @DisplayName("手机号脱敏只回脱敏值")
    void mask() throws Exception {
        mockMvc.perform(get("/api/hutool/mask").param("mobile", "13812345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.masked").value("138****5678"));
    }

    @Test
    @DisplayName("非法手机号返回 400，不把原值回显出去")
    void maskRejectsInvalidMobile() throws Exception {
        mockMvc.perform(get("/api/hutool/mask").param("mobile", "123"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("手机号")))
                // 脱敏失败也不该把号码漏出去
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("123"))));
    }

    @Test
    @DisplayName("身份证脱敏")
    void maskIdCard() throws Exception {
        mockMvc.perform(get("/api/hutool/mask/id-card").param("idCard", "110101199003071233"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.masked").value("110***********1233"));
    }

    @Test
    @DisplayName("校验结果不带被校验的值")
    void validate() throws Exception {
        mockMvc.perform(get("/api/hutool/validate").param("value", "13812345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("mobile"))
                .andExpect(jsonPath("$.valid").value(true));

        mockMvc.perform(get("/api/hutool/validate").param("value", "dev@").param("type", "email"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));
    }

    @Test
    @DisplayName("不认识的校验类型返回 400")
    void validateRejectsUnknownType() throws Exception {
        mockMvc.perform(get("/api/hutool/validate").param("value", "13812345678").param("type", "emial"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("mobile / email / citizen-id")));
    }

    @Test
    @DisplayName("加解密往返")
    void crypto() throws Exception {
        mockMvc.perform(get("/api/hutool/crypto").param("text", "hello"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plain").value("hello"))
                .andExpect(jsonPath("$.cipher").value(org.hamcrest.Matchers.not("hello")));
    }

    @Test
    @DisplayName("summary 返回对象而不是把 JSON 串包一层")
    void summaryReturnsObject() throws Exception {
        mockMvc.perform(get("/api/hutool/summary")
                        .param("orderNo", "SO1")
                        .param("mobile", "13812345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value("SO1"))
                .andExpect(jsonPath("$.mobileMasked").value("138****5678"));
    }

    @Test
    @DisplayName("summary/json 返回纯文本 JSON")
    void summaryJsonIsPlainText() throws Exception {
        mockMvc.perform(get("/api/hutool/summary/json")
                        .param("orderNo", "SO1")
                        .param("mobile", "13812345678"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"orderNo\":\"SO1\"")));
    }

    @Test
    @DisplayName("日期差正常返回 6")
    void days() throws Exception {
        mockMvc.perform(get("/api/hutool/days").param("start", "2026-12-01").param("end", "2026-12-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(6));
    }

    @Test
    @DisplayName("非法日期返回 400，不是 500")
    void daysRejectsInvalidDate() throws Exception {
        mockMvc.perform(get("/api/hutool/days").param("start", "abc").param("end", "2026-12-07"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"));

        // 13 月 45 日：宽松解析会静默变成 2027-02-14，必须拒掉
        mockMvc.perform(get("/api/hutool/days").param("start", "2026-13-45").param("end", "2026-12-07"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("未知路径仍是 404")
    void unknownPath() throws Exception {
        mockMvc.perform(get("/api/hutool/nope"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("日期带尾随内容或时分秒时 400，不再被安静截断")
    void daysRejectsTrailingGarbage() throws Exception {
        for (String bad : new String[]{"2026-12-07 10:30:00", "2026-12-07xyz", "2026-1-5"}) {
            mockMvc.perform(get("/api/hutool/days").param("start", bad).param("end", "2026-12-01"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("bad-request"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("yyyy-MM-dd")));
        }
    }

    @Test
    @DisplayName("少传必填参数也走统一信封，并指出漏了哪个参数")
    void missingParameterUsesSameEnvelope() throws Exception {
        mockMvc.perform(get("/api/hutool/mask"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("mobile")));
    }
}
