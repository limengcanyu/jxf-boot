package org.asura.okhttp.controller;

import org.asura.okhttp.service.ResourceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 资源读取三端点的路由与错误映射。
 *
 * <p>这里只钉"参数怎么传给 service、异常怎么变 400"；真正读文件的行为在
 * {@code ResourceServiceTest} 里用真实资源验证。
 */
class ResourceControllerTest {

    private final ResourceService resourceService = mock(ResourceService.class);
    private final MockMvc mockMvc =
            MockMvcBuilders.standaloneSetup(new ResourceController(resourceService)).build();

    @Test
    @DisplayName("三个端点分别走 service 的三个方法，location 缺省时用默认值")
    void routesToServiceWithDefaultLocation() throws Exception {
        when(resourceService.readFromClassPath(anyString())).thenReturn("cp");
        when(resourceService.readFromResourceLoader(anyString())).thenReturn("loader");
        when(resourceService.readFromFileSystem(anyString())).thenReturn("file");

        mockMvc.perform(get("/resource/classpath"))
                .andExpect(status().isOk()).andExpect(content().string("cp"));
        mockMvc.perform(get("/resource/loader"))
                .andExpect(status().isOk()).andExpect(content().string("loader"));
        mockMvc.perform(get("/resource/file").param("path", "pom.xml"))
                .andExpect(status().isOk()).andExpect(content().string("file"));

        verify(resourceService).readFromClassPath("client/ds.crt");
        verify(resourceService).readFromResourceLoader("classpath:client/ds.crt");
        verify(resourceService).readFromFileSystem("pom.xml");
    }

    @Test
    @DisplayName("显式 location 覆盖默认值")
    void explicitLocationWins() throws Exception {
        when(resourceService.readFromClassPath(anyString())).thenReturn("x");

        mockMvc.perform(get("/resource/classpath").param("location", "a/b.txt"))
                .andExpect(status().isOk());

        verify(resourceService).readFromClassPath("a/b.txt");
    }

    @Test
    @DisplayName("service 抛 IllegalArgumentException（资源不存在/路径越界）→ 400 + error 文案")
    void illegalArgumentBecomesBadRequest() throws Exception {
        when(resourceService.readFromFileSystem(anyString()))
                .thenThrow(new IllegalArgumentException("路径越界，只允许读取 /srv 之下的文件"));

        mockMvc.perform(get("/resource/file").param("path", "../etc/passwd"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("路径越界，只允许读取 /srv 之下的文件"));
    }

    @Test
    @DisplayName("file 端点缺 path 参数时 400")
    void fileEndpointRequiresPath() throws Exception {
        mockMvc.perform(get("/resource/file")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("资源超过上限 → 400，不是 500 也不是静默截断")
    void oversizeResourceBecomesBadRequest() throws Exception {
        when(resourceService.readFromClassPath(anyString()))
                .thenThrow(new IllegalArgumentException("资源超过 1048576 字节上限：big.txt"));

        mockMvc.perform(get("/resource/classpath").param("location", "big.txt"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("资源超过 1048576 字节上限：big.txt"));
    }
}
