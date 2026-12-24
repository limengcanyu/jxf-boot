package org.asura.fastexcel;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Excel 导出：两个 sheet + 正确的响应头")
class ExportIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    private EntityExchangeResult<byte[]> export() {
        return client.get().uri("/export/export-excel").exchange()
                .expectBody(byte[].class).returnResult();
    }

    @Test
    @DisplayName("产出的确实是 xlsx，Content-Type 不是 .xls 的老类型")
    void contentType() {
        EntityExchangeResult<byte[]> response = export();

        assertThat(response.getStatus().value()).isEqualTo(200);
        assertThat(response.getResponseHeaders().getFirst(HttpHeaders.CONTENT_TYPE))
                .isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    }

    @Test
    @DisplayName("中文文件名同时给 filename 与 filename*，老新浏览器都不乱码")
    void contentDisposition() {
        String disposition = export().getResponseHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);

        assertThat(disposition).contains("attachment");
        assertThat(disposition).contains("filename=\"export.xlsx\"");
        assertThat(disposition).contains("filename*=UTF-8''");
        // 空格要编成 %20 而不是 +（这里没有空格，但中文必须是百分号编码）
        assertThat(disposition).doesNotContain("+");
    }

    @Test
    @DisplayName("文件能被读回来：sheet1 是动态列，sheet2 是固定列")
    void bothSheetsReadable() {
        byte[] xlsx = export().getResponseBody();
        assertThat(xlsx).isNotNull();

        // sheet1 连表头一起读（headRowNumber=0），才能看到动态列名
        List<Map<Integer, String>> dynamicAll = XlsxFixtures.read(xlsx, "sheet1", 0);
        List<Map<Integer, String>> fixedRows = XlsxFixtures.read(xlsx, "sheet2");

        // 表头：3 个固定列 + 4 个由 bodyNumber 汇总出来的动态列
        assertThat(dynamicAll.getFirst().values())
                .contains("项目", "阶段", "标识", "biw001", "biw002", "biw003", "biw004");
        // 表头 + 2 条数据
        assertThat(dynamicAll).hasSize(3);
        assertThat(dynamicAll.get(1).values()).contains("project001", "stage001", "bli001", "1", "2", "3", "4");

        // sheet2：表头 + 两条固定列示例数据
        assertThat(fixedRows).hasSize(2);
        assertThat(fixedRows.getFirst().values()).contains("project001", "stage001", "bli001");
    }
}
