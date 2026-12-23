package org.asura.graphql.controller;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 契约：客户端真正能看到的东西。
 *
 * <p>不用 {@code GraphQlTester} 的原因有两个：spring-graphql 2.1.0 已经移除了
 * {@code GraphQlTester.create(GraphQlSource)}（只剩基于 {@code GraphQlTransport} 的 builder），
 * 自己拼一个 transport 只是把测试绑死在某个小版本上；而这些断言本来关心的就是
 * "POST /graphql 返回什么 JSON、状态码是多少"，用原生 HttpClient 更直接。
 *
 * <p>计数断言一律用执行前后的差值，不写死绝对值：同一个 context 共享内存仓储，
 * 写死 {@code == 1} 会因为方法执行顺序变成偶发红。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GraphQlApiIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    int port;

    @Test
    @DisplayName("按 id 查书，连带解析出作者")
    void queriesBookWithAuthor() {
        JsonNode book = data(query("""
                { book(id: "b1") { id title year priceCents author { name country } } }
                """)).get("book");

        assertThat(book.get("title").asString()).isEqualTo("看不见的城市");
        assertThat(book.get("year").asInt()).isEqualTo(1972);
        assertThat(book.get("priceCents").asInt()).isEqualTo(4500);
        assertThat(book.get("author").get("name").asString()).isEqualTo("伊塔洛·卡尔维诺");
        assertThat(book.get("author").get("country").asString()).isEqualTo("意大利");
    }

    @Test
    @DisplayName("分页返回 page/size/total，items 条数等于 size（不是把全量吐出来）")
    void paginatesWithMetadata() {
        JsonNode page = data(query("""
                { books(page: 2, size: 3) { page size total items { id } } }
                """)).get("books");

        assertThat(page.get("page").asInt()).isEqualTo(2);
        assertThat(page.get("size").asInt()).isEqualTo(3);
        assertThat(page.get("items").size()).isEqualTo(3);
        assertThat(page.get("total").asInt()).isGreaterThanOrEqualTo(8);
    }

    @Test
    @DisplayName("size 超限：一条 INVALID_INPUT，data.books 为 null，且不会变成两条错误")
    void rejectsOversizedPage() {
        JsonNode body = query("{ books(size: 99) { total } }");

        assertThat(body.get("errors").size()).isEqualTo(1);
        assertThat(body.get("errors").get(0).get("extensions").get("code").asString()).isEqualTo("INVALID_INPUT");
        assertThat(body.get("data").get("books").isNull()).isTrue();
    }

    @Test
    @DisplayName("页号取到 int 上限：返回空页 + 正确 total，不是 INTERNAL_ERROR")
    void hugePageReturnsEmptyPage() {
        JsonNode page = data(query("""
                { books(page: 2147483647, size: 20) { page size total items { id } } }
                """)).get("books");

        assertThat(page.get("items")).isEmpty();
        assertThat(page.get("total").asInt()).isGreaterThanOrEqualTo(8);
        assertThat(page.get("page").asInt()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("递归深查询被深度限制挡在 DataFetcher 之前")
    void rejectsDeeplyNestedQuery() {
        int batchBefore = stat("bookBatchCalls");
        int singleBefore = stat("bookSingleCalls");

        JsonNode body = query("""
                { authors { books { author { books { author { books { author { books { author { books { author { name } } } } } } } } } } } }
                """);

        assertThat(body.get("errors").toString()).contains("maximum query depth");
        // 错误码要和业务错误同一套契约，否则前端只能去匹配英文报错文本
        assertThat(body.get("errors").get(0).get("extensions").get("code").asString())
                .isEqualTo("QUERY_TOO_DEEP");
        assertThat(body.get("errors").get(0).get("extensions").get("classification").asString())
                .isEqualTo("ExecutionAborted");
        // 静态检查发生在执行前，后端一次查询都不该发出去
        assertThat(stat("bookBatchCalls")).isEqualTo(batchBefore);
        assertThat(stat("bookSingleCalls")).isEqualTo(singleBefore);
    }

    @Test
    @DisplayName("深度边界：第 8 层放行，第 9 层拦住")
    void depthLimitBoundaryIsExact() {
        JsonNode allowed = query("""
                { authors { books { author { books { author { books { author { name } } } } } } } }
                """);
        assertThat(allowed.get("errors")).isNull();

        JsonNode blocked = query("""
                { authors { books { author { books { author { books { author { books { title } } } } } } } } }
                """);
        assertThat(blocked.get("errors").get(0).get("extensions").get("code").asString())
                .isEqualTo("QUERY_TOO_DEEP");
    }

    @Test
    @DisplayName("业务查询夹带 __typename 不能绕过深度限制（Apollo 等客户端默认就会加）")
    void typenameDoesNotBypassDepthLimit() {
        // 修之前：顶层出现 __typename → 整条请求被判成自省 → 用 20 的预算跑完，
        // 实测把 9 层查询完整执行、返回几十 KB。修之后必须和纯业务查询一样被拦。
        JsonNode body = query("""
                { authors { books { author { books { author { books { author { books { title } } } } } } } } __typename }
                """);

        assertThat(body.get("errors").get(0).get("extensions").get("code").asString())
                .isEqualTo("QUERY_TOO_DEEP");
        assertThat(body.get("data")).isNull();
    }

    @Test
    @DisplayName("GraphiQL 的标准自省查询（深度 13）不被深度限制挡住")
    void allowsGraphiqlIntrospectionQuery() {
        // 这段就是 GraphiQL 打开页面时发的原样文档；被挡住的话 UI 的 schema 面板全空，服务端日志却没有异常
        JsonNode body = query("""
                query IntrospectionQuery {
                  __schema {
                    queryType { name }
                    mutationType { name }
                    types { ...FullType }
                  }
                }
                fragment FullType on __Type {
                  kind
                  name
                  fields(includeDeprecated: true) {
                    name
                    args { ...InputValue }
                    type { ...TypeRef }
                  }
                }
                fragment InputValue on __InputValue {
                  name
                  type { ...TypeRef }
                }
                fragment TypeRef on __Type {
                  kind
                  name
                  ofType { kind name ofType { kind name ofType { kind name ofType { kind name
                    ofType { kind name ofType { kind name ofType { kind name } } } } } } }
                }
                """);

        assertThat(body.get("errors")).isNull();
        JsonNode schema = data(body).get("__schema");
        assertThat(schema.get("queryType").get("name").asString()).isEqualTo("Query");
        assertThat(schema.get("types").toString()).contains("Book", "Author");
        assertThat(schema.get("types").toString()).contains("addBook");
    }

    @Test
    @DisplayName("authors.books 走批量：3 个作者只多查 1 次")
    void batchesAuthorBooks() {
        int before = stat("bookBatchCalls");

        JsonNode authors = data(query("{ authors { name books { title } } }")).get("authors");

        assertThat(authors.size()).isEqualTo(3);
        assertThat(authors.get(0).get("books").size()).isEqualTo(3);
        assertThat(stat("bookBatchCalls") - before)
                .as("3 个作者的 books 应只触发 1 次批量查询，若退化成 N+1 这里会是 3")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Book.author 反方向同样走批量：3 本书只多查 1 次作者")
    void batchesBookAuthors() {
        int before = stat("authorBatchCalls");

        JsonNode items = data(query("{ books(page: 1, size: 3) { items { title author { name } } } }"))
                .get("books").get("items");

        assertThat(items.get(0).get("author").get("name").asString()).isEqualTo("伊塔洛·卡尔维诺");
        assertThat(stat("authorBatchCalls") - before).isEqualTo(1);
    }

    @Test
    @DisplayName("mutation 写入后能被查回，总数加一")
    void addsBookAndReadsItBack() {
        int before = stat("totalBooks");

        JsonNode created = data(query("""
                mutation { addBook(input: {title: "寒冬夜行人", authorId: "a2", year: 2021, priceCents: 2600}) {
                    id title year } }
                """)).get("addBook");

        assertThat(created.get("title").asString()).isEqualTo("寒冬夜行人");
        assertThat(stat("totalBooks")).isEqualTo(before + 1);

        JsonNode reread = data(query("{ book(id: \"" + created.get("id").asString() + "\") { priceCents } }"));
        assertThat(reread.get("book").get("priceCents").asInt()).isEqualTo(2600);
    }

    @Test
    @DisplayName("作者不存在：错误码 AUTHOR_NOT_FOUND")
    void reportsUnknownAuthor() {
        JsonNode body = query("""
                mutation { addBook(input: {title: "无主之书", authorId: "nobody", year: 2020, priceCents: 100}) { id } }
                """);

        assertThat(body.get("errors").size()).isEqualTo(1);
        assertThat(body.get("errors").get(0).get("extensions").get("code").asString()).isEqualTo("AUTHOR_NOT_FOUND");
    }

    @Test
    @DisplayName("字段越界：错误码 INVALID_INPUT")
    void reportsInvalidField() {
        JsonNode body = query("""
                mutation { addBook(input: {title: "时间旅行", authorId: "a1", year: 999, priceCents: 100}) { id } }
                """);

        assertThat(body.get("errors").size()).isEqualTo(1);
        assertThat(body.get("errors").get(0).get("extensions").get("code").asString()).isEqualTo("INVALID_INPUT");
        assertThat(body.get("errors").get(0).get("message").asString()).contains("1000..2100");
    }

    @Test
    @DisplayName("查不到的书返回 null + BOOK_NOT_FOUND，data 不为 null")
    void returnsNullForMissingBook() {
        JsonNode body = query("{ book(id: \"nope\") { title } }");

        assertThat(body.get("data").get("book").isNull()).isTrue();
        assertThat(body.get("errors").get(0).get("extensions").get("code").asString()).isEqualTo("BOOK_NOT_FOUND");
    }

    @Test
    @DisplayName("写错字段名是 schema 校验错误，HTTP 仍是 200（GraphQL 的约定），且错误码可判断")
    void reportsUnknownField() {
        HttpResponse<String> response = post("{\"query\":\"{ bookx { id } }\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("errors")).isNotNull();
        assertThat(body.get("errors").get(0).get("message").asString()).contains("bookx");
    }

    @Test
    @DisplayName("schema 校验错误也带 code：未知字段是 GRAPHQL_VALIDATION_FAILED，不是 undefined")
    void codesValidationErrors() {
        JsonNode error = query("{ bookx { id } }").get("errors").get(0);

        // 修之前这里只有 extensions.classification: ValidationError，客户端按 code 分支拿到 undefined
        assertThat(error.get("extensions").get("code").asString()).isEqualTo("GRAPHQL_VALIDATION_FAILED");
        assertThat(error.get("extensions").get("classification").asString()).isEqualTo("ValidationError");
        assertThat(error.get("locations").get(0).get("line").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("语法错是 GRAPHQL_PARSE_FAILED：和字段写错分开，客户端才知道该看文档还是看 schema")
    void codesParseErrors() {
        JsonNode error = query("{ books { ").get("errors").get(0);

        assertThat(error.get("extensions").get("code").asString()).isEqualTo("GRAPHQL_PARSE_FAILED");
        assertThat(error.get("extensions").get("classification").asString()).isEqualTo("InvalidSyntax");
    }

    @Test
    @DisplayName("业务错误带 path 与行列号：客户端把它挂回具体字段，而不是整条响应作废")
    void errorsCarryPathAndLocation() {
        JsonNode error = query("{ book(id: \"nope\") { title } }").get("errors").get(0);

        assertThat(error.get("path").toString()).isEqualTo("[\"book\"]");
        assertThat(error.get("locations").get(0).get("line").asInt()).isEqualTo(1);
        assertThat(error.get("locations").get(0).get("column").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("跨域：预检与真实请求都回 Access-Control-Allow-Origin，前端 dev server 才连得上")
    void allowsCrossOriginRequests() {
        HttpResponse<String> preflight = send("OPTIONS", "http://localhost:5173", null);
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://localhost:5173");
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Methods").orElse("")).contains("POST");
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers").orElse("")).containsIgnoringCase("content-type");
        assertThat(preflight.headers().firstValue("Access-Control-Max-Age")).hasValue("3600");

        HttpResponse<String> actual = send("POST", "http://localhost:5173", "{\"query\":\"{ stats { totalBooks } }\"}");
        assertThat(actual.statusCode()).isEqualTo(200);
        assertThat(actual.headers().firstValue("Access-Control-Allow-Origin")).hasValue("http://localhost:5173");
    }

    @Test
    @DisplayName("GET /graphql/schema 返回打印后的 SDL")
    void servesSchemaPrinter() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create(base() + "/graphql/schema")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("type Query").contains("type BookPage").contains("authorBatchCalls");
    }

    @Test
    @DisplayName("/graphiql 307 重定向到带 path 参数的调试页")
    void redirectsToGraphiql() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create(base() + "/graphiql")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(307);
        assertThat(response.headers().firstValue("Location")).hasValueSatisfying(
                location -> assertThat(location).contains("path=/graphql"));
    }

    @Test
    @DisplayName("body 不是 JSON 时返回 400，而不是 200 加一个看不懂的错误")
    void rejectsMalformedJson() {
        HttpResponse<String> response = post("not-json");

        assertThat(response.statusCode()).isEqualTo(400);
    }

    private String base() {
        return "http://localhost:" + port;
    }

    private JsonNode query(String graphQl) {
        HttpResponse<String> response = post(MAPPER.writeValueAsString(MAPPER.createObjectNode().put("query", graphQl)));
        assertThat(response.statusCode()).as("HTTP 状态：%s", response.body()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private JsonNode data(JsonNode body) {
        assertThat(body.get("errors")).as("不应有错误：%s", body).isNull();
        return body.get("data");
    }

    private int stat(String field) {
        return data(query("{ stats { " + field + " } }")).get("stats").get(field).asInt();
    }

    private HttpResponse<String> post(String json) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/graphql"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (Exception exception) {
            throw new IllegalStateException("请求失败", exception);
        }
    }

    /** 带 Origin 的请求：method=OPTIONS 时按浏览器预检的形状发（带 Access-Control-Request-*）。 */
    private HttpResponse<String> send(String method, String origin, String body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base() + "/graphql"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Origin", origin);
            if ("OPTIONS".equals(method)) {
                builder.header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type")
                        .method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(body));
            }
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception exception) {
            throw new IllegalStateException("请求失败", exception);
        }
    }
}
