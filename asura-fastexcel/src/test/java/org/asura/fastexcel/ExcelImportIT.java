package org.asura.fastexcel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 导入接口的端到端行为。
 *
 * <p>两条"曾经是坏的"必须钉住：{@code uploadFullConfigBom} 原来把每行零件号置 null 再校验，
 * 传什么文件都 400；行号原来少 1，提示"第1行"实际是表头。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "asura.fastexcel.max-rows=100")
@AutoConfigureTestRestTemplate
@DisplayName("Excel 导入：解析 + 校验 + 结构化返回")
class ExcelImportIT {

    @Autowired
    private TestRestTemplate rest;

    private ResponseEntity<Map> upload(String path, byte[] content, String fileName) {
        ByteArrayResource file = new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName;
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return rest.postForEntity(path, new HttpEntity<>(body, headers), Map.class);
    }

    /** 通用动态列模板：项目/阶段/标识/备注 + 两个动态列 */
    @SafeVarargs
    private byte[] dynamicSheet(List<Object>... rows) throws IOException {
        return XlsxFixtures.build(
                List.of("项目", "阶段", "标识", "备注", "项目A-阶段1", "项目A-阶段2"),
                java.util.Arrays.asList(rows));
    }

    @Test
    @DisplayName("正常导入：返回结构化数据，行号是 Excel 里看得见的行号")
    void importOk() throws IOException {
        byte[] xlsx = dynamicSheet(
                java.util.Arrays.asList("P1", "S1", "ID-1", "备注1", "10", "20"),
                java.util.Arrays.asList("P1", "S1", "ID-2", "备注2", "11", ""));

        ResponseEntity<Map> response = upload("/api/excel/uploadAndParseExcel", xlsx, "ok.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        Map body = response.getBody();
        assertThat(body.get("rowCount")).isEqualTo(2);

        List<Map> rows = (List<Map>) body.get("rows");
        // 表头是第 1 行，第一条数据是第 2 行
        assertThat(rows.get(0).get("rowNum")).isEqualTo(2);
        assertThat(rows.get(1).get("rowNum")).isEqualTo(3);

        Map fixed = (Map) rows.get(0).get("fixedColumn");
        assertThat(fixed.get("project")).isEqualTo("P1");
        assertThat(fixed.get("identifier")).isEqualTo("ID-1");

        // 动态列：空单元格不生成明细，所以第一行 2 条、第二行 1 条
        assertThat((List) rows.get(0).get("dynamicColumns")).hasSize(2);
        assertThat((List) rows.get(1).get("dynamicColumns")).hasSize(1);

        // 元数据映射不该出现在响应里
        assertThat(fixed).doesNotContainKeys(
                "headToIndexName", "indexNameToHead", "indexNameToIndexValue", "fieldNameToIndexName");
    }

    @Test
    @DisplayName("缺固定列直接拒，并说清缺哪一列")
    void missingFixedColumn() throws IOException {
        byte[] xlsx = XlsxFixtures.build(
                List.of("项目", "标识", "备注", "项目A-阶段1"),
                List.of(List.of("P1", "ID-1", "备注1", "10")));

        ResponseEntity<Map> response = upload("/api/excel/uploadAndParseExcel", xlsx, "missing.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("缺少必填固定列").contains("阶段");
    }

    @Test
    @DisplayName("校验失败时给的是 Excel 行号")
    void validationErrorUsesExcelRowNumber() throws IOException {
        byte[] xlsx = dynamicSheet(
                java.util.Arrays.asList("P1", "S1", "ID-1", "备注1", "10"),
                java.util.Arrays.asList("P1", "", "ID-2", "备注2", "11"));

        ResponseEntity<Map> response = upload("/api/excel/uploadAndParseExcel", xlsx, "blank.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        // 第二条数据在 Excel 第 3 行（表头占第 1 行）
        assertThat(response.getBody().get("msg").toString())
                .contains("Excel 第3行")
                .contains("阶段");
    }

    @Test
    @DisplayName("全配置 BOM 模板能正常导入（整改前这个接口恒 400）")
    void importBom() throws IOException {
        byte[] xlsx = XlsxFixtures.build(
                List.of("序号", "PSS", "FG", "POS", "层级", "零件号", "零件英文名称", "零件中文名称",
                        "用量", "样车编号1"),
                List.of(
                        List.of(1, "050", "2600", "020", 1, "6608107027", "TANK", "膨胀水壶", 1, "Y"),
                        List.of(2, "050", "2600", "020", 1, "6608107028", "HOSE", "水管", 2, "N")));

        ResponseEntity<Map> response = upload("/api/excel/uploadFullConfigBom", xlsx, "bom.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("rowCount")).isEqualTo(2);

        List<Map> rows = (List<Map>) response.getBody().get("rows");
        Map fixed = (Map) rows.get(0).get("fixedColumn");
        assertThat(fixed.get("partNumber")).isEqualTo("6608107027");
        assertThat(fixed.get("usageQuantity")).isEqualTo(1);

        Map dynamic = (Map) ((List) rows.get(0).get("dynamicColumns")).get(0);
        assertThat(dynamic.get("prototypeNumber")).isEqualTo("样车编号1");
        assertThat(dynamic.get("partUsedFlag")).isEqualTo("Y");
        // 动态列的零件号来自固定列，不是空的
        assertThat(dynamic.get("partNumber")).isEqualTo("6608107027");
    }

    @Test
    @DisplayName("非 Excel 文件在解析前就被拒")
    void rejectNonExcel() {
        ResponseEntity<Map> response = upload("/api/excel/uploadAndParseExcel",
                "hello".getBytes(), "hello.txt");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("仅支持 Excel");
    }

    @Test
    @DisplayName("数据行超过上限时拒绝，不静默截断")
    void rejectTooManyRows() throws IOException {
        // 这个上下文里 max-rows=100
        List<List<Object>> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 101; i++) {
            rows.add(List.of("P1", "S1", "ID-" + i, "备注", "1"));
        }
        byte[] xlsx = XlsxFixtures.build(
                List.of("项目", "阶段", "标识", "备注", "项目A-阶段1"), rows);

        ResponseEntity<Map> response = upload("/api/excel/uploadAndParseExcel", xlsx, "big.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("超过上限");
    }

    @Test
    @DisplayName("损坏/截断的 xlsx 是 400（文件问题），不是 500（服务端问题）")
    void corruptedXlsxIsBadRequest() {
        byte[] truncated = new byte[] {'P', 'K', 3, 4, 0, 0, 0};

        ResponseEntity<Map> response = upload("/api/excel/uploadFullConfigBom", truncated, "broken.xlsx");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).containsAnyOf("无法解析 Excel 文件", "没有表头");
    }

    @Test
    @DisplayName("数字列写 1.0 认作 1；写 abc 报 400 并指出第几行哪一列")
    void numericCellsAreLenientAndDiagnosable() throws IOException {
        List<String> head = List.of("序号", "PSS", "FG", "POS", "层级", "零件号", "零件英文名称",
                "零件中文名称", "用量", "样车编号1");

        byte[] ok = XlsxFixtures.build(head, List.of(
                List.of("1.0", "050", "2600", "020", "2.0", "6608107027", "TANK", "膨胀水壶", "1,000", "Y")));
        ResponseEntity<Map> okResponse = upload("/api/excel/uploadFullConfigBom", ok, "ok.xlsx");
        assertThat(okResponse.getStatusCode().value()).isEqualTo(200);
        Map fixed = (Map) ((Map) ((List) okResponse.getBody().get("rows")).get(0)).get("fixedColumn");
        assertThat(fixed.get("serialNumber")).isEqualTo(1);
        assertThat(fixed.get("usageQuantity")).isEqualTo(1000);

        byte[] bad = XlsxFixtures.build(head, List.of(
                List.of("abc", "050", "2600", "020", "1", "6608107027", "TANK", "膨胀水壶", "1", "Y")));
        ResponseEntity<Map> badResponse = upload("/api/excel/uploadFullConfigBom", bad, "bad.xlsx");
        assertThat(badResponse.getStatusCode().value()).isEqualTo(400);
        assertThat(badResponse.getBody().get("msg").toString())
                .contains("第2行").contains("[序号]").contains("[abc]");
    }

    @Test
    @DisplayName("整改前那两个空壳接口已经不存在")
    void shellEndpointsRemoved() {
        assertThat(rest.getForEntity("/api/excel/hello", Map.class).getStatusCode().value()).isEqualTo(404);
        assertThat(upload("/api/excel/upload", "x".getBytes(), "x.xlsx").getStatusCode().value())
                .isEqualTo(404);
    }

    // ------------------------------------------------------------------
    // 框架自己抛的错误：形状必须和业务错一样是 {"code":…,"msg":…} 的 JSON
    // ------------------------------------------------------------------

    /** 原样发一个请求：可以指定 Content-Type 与 Accept，也可以都不指定。 */
    private ResponseEntity<String> raw(HttpMethod method, String path, String body,
                                       MediaType contentType, String accept) {
        HttpHeaders headers = new HttpHeaders();
        if (contentType != null) {
            headers.setContentType(contentType);
        }
        if (accept != null) {
            headers.set(HttpHeaders.ACCEPT, accept);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private static void assertJsonEnvelope(ResponseEntity<String> response, int status, String mustContain) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON))
                .as("错误响应必须是 JSON，实际是 %s", response.getHeaders().getContentType())
                .isTrue();
        assertThat(response.getBody()).contains("\"code\":" + status).contains(mustContain);
        // Boot 默认体才有的字段，出现就说明这条错误没被接住
        assertThat(response.getBody()).doesNotContain("\"timestamp\"");
    }

    @Test
    @DisplayName("拿 JSON 打导入接口 → 415（改造前是 400 且把框架英文原文回给了调用方）")
    void jsonBodyOnImportIs415() {
        ResponseEntity<String> response = raw(HttpMethod.POST, "/api/excel/uploadAndParseExcel",
                "{\"project\":\"P1\"}", MediaType.APPLICATION_JSON, null);

        assertJsonEnvelope(response, 415, "该接口只接受 multipart/form-data");
        assertThat(response.getBody()).contains("收到的是：application/json")
                .doesNotContain("Current request is not a multipart request");
    }

    @Test
    @DisplayName("连 Content-Type 都没带 → 415，说清是没指定")
    void missingContentTypeOnImportIs415() {
        ResponseEntity<String> response = raw(HttpMethod.POST, "/api/excel/uploadAndParseExcel",
                null, null, null);

        assertJsonEnvelope(response, 415, "请求没有指定 Content-Type");
    }

    @Test
    @DisplayName("声明了 multipart 但 body 对不上 boundary → 400，且仍是 JSON 信封")
    void brokenMultipartBodyIs400() {
        ResponseEntity<String> response = raw(HttpMethod.POST, "/api/excel/uploadAndParseExcel",
                "not really multipart", MediaType.parseMediaType("multipart/form-data; boundary=----broken"), null);

        // 实测：Tomcat 不抛"解析失败"，而是解析出 0 个 part，于是 Spring 报"少了 file"。
        // 两种情况对调用方都是"请求体没发对"，400 + 点名字段比 500 有用得多
        assertJsonEnvelope(response, 400, "缺少必要参数：file");
        assertThat(response.getBody()).doesNotContain("Failed to parse");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 JSON 404（改造前是 Boot 的 Whitelabel HTML 页）")
    void unknownPathStaysJsonEvenForHtmlClient() {
        ResponseEntity<String> response = raw(HttpMethod.GET, "/api/excel/nope", null, null, "text/html");

        assertJsonEnvelope(response, 404, "接口不存在：/api/excel/nope");
        assertThat(response.getBody()).doesNotContain("<html").doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 有 body（改造前是 405 + 空 body）")
    void wrongMethodKeepsBodyEvenForXmlClient() {
        ResponseEntity<String> response = raw(HttpMethod.GET, "/api/excel/uploadAndParseExcel",
                null, null, "application/xml");

        assertJsonEnvelope(response, 405, "请求方法不支持");
        assertThat(response.getBody()).contains("POST");
    }

    @Test
    @DisplayName("合法的 multipart 上传 + Accept: application/xml → 406，不是 500")
    void acceptableUploadWithXmlAcceptIs406() throws IOException {
        byte[] xlsx = dynamicSheet(
                java.util.Arrays.asList("P1", "S1", "ID-1", "备注1", "10"));

        ByteArrayResource file = new ByteArrayResource(xlsx) {
            @Override
            public String getFilename() {
                return "ok.xlsx";
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set(HttpHeaders.ACCEPT, "application/xml");

        ResponseEntity<String> response = rest.exchange("/api/excel/uploadAndParseExcel",
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);

        assertJsonEnvelope(response, 406, "Accept 无法满足");
        assertThat(response.getBody()).contains("application/json");
    }
}
