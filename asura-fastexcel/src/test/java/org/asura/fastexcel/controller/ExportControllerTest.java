package org.asura.fastexcel.controller;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.fastexcel.XlsxFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 导出最容易出两类问题，且都在浏览器侧才现形：
 * <b>Content-Type 写成 .xls 的老类型</b>（部分客户端按旧格式打开），
 * <b>中文文件名只给百分号编码</b>（老浏览器显示乱码）。所以这里断言的是响应头，不只是"没抛异常"。
 */
@DisplayName("ExportController：两个 sheet 的 xlsx 导出")
class ExportControllerTest {

    private final ExportController controller = new ExportController();

    @Test
    @DisplayName("响应头：xlsx 的正式 MIME + RFC 5987 双写文件名")
    void setsXlsxHeaders() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.exportExcel(response);

        assertThat(response.getContentType())
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader("Content-Disposition"))
                .contains("attachment;")
                .contains("filename=\"export.xlsx\"")
                .contains("filename*=UTF-8''")
                .doesNotContain("动态导出.xlsx");
    }

    @Test
    @DisplayName("产出的确实是能读的 xlsx：sheet1 动态列 2 行、sheet2 固定列 2 行")
    void writesTwoReadableSheets() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.exportExcel(response);

        byte[] xlsx = response.getContentAsByteArray();
        assertThat(xlsx).isNotEmpty();

        List<Map<Integer, String>> dynamicSheet = XlsxFixtures.read(xlsx, "sheet1");
        assertThat(dynamicSheet).hasSize(2);
        assertThat(dynamicSheet.get(0)).containsEntry(0, "project001").containsEntry(1, "stage001")
                .containsEntry(2, "bli001");
        assertThat(dynamicSheet.get(1)).containsEntry(0, "project002");

        List<Map<Integer, String>> headRow = XlsxFixtures.read(xlsx, "sheet1", 0);
        assertThat(headRow).isNotEmpty();
        assertThat(headRow.get(0).values()).as("表头是固定列 3 个 + 动态列 biw001~biw004")
                .containsExactly("项目", "阶段", "标识", "biw001", "biw002", "biw003", "biw004");

        List<Map<Integer, String>> fixedSheet = XlsxFixtures.read(xlsx, "sheet2");
        assertThat(fixedSheet).hasSize(2);
        assertThat(fixedSheet.get(0)).containsEntry(0, "project001").containsEntry(2, "bli001");
    }

    @Test
    @DisplayName("取响应流就失败时原样抛 IOException，不用 RuntimeException 包装")
    void propagatesIOException() throws Exception {
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenThrow(new IOException("client aborted"));

        assertThatThrownBy(() -> controller.exportExcel(response))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("client aborted");
    }

    @Test
    @DisplayName("写到一半失败按 RuntimeException 抛出（响应头已发出，改状态码没意义）")
    void propagatesRuntimeFailureWhileWriting() throws Exception {
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenReturn(new ServletOutputStream() {
            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener writeListener) {
                // 测试不涉及异步写
            }

            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        });

        assertThatThrownBy(() -> controller.exportExcel(response)).isInstanceOf(RuntimeException.class);
    }

}