package org.asura.ddd.structure.order;

import org.asura.ddd.structure.testsupport.HttpApi;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 下单到完成的整条链路，全部走真实 HTTP。
 * <p>
 * 每个用例用自己新建的商品，互不干扰——不靠 {@code @TestMethodOrder} 强行排序，
 * 否则单跑某一条就会因为"前置用例没执行"而红，这种测试等于没有。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:ddd_order_flow;MODE=MySQL;DB_CLOSE_DELAY=-1")
class OrderFlowIT {

    private static final String ADDRESS = """
            {"province":"浙江省","city":"杭州市","district":"西湖区","detail":"文三路 100 号","zipCode":"310000"}""";

    @LocalServerPort
    int port;

    @Test
    void placingOrderReservesStockAndComputesTotal() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k1", 10, "399.00");

        HttpApi.Response placed = api.post("/api/orders", order("u1", "k1", 3));

        assertThat(placed.status()).isEqualTo(201);
        assertThat(placed.text("status")).isEqualTo("PENDING");
        assertThat(placed.json().get("totalAmount").decimalValue()).isEqualByComparingTo("1197.00");
        assertThat(placed.json().get("items").get(0).get("productName").asString()).isEqualTo("商品-k1");

        HttpApi.Response stock = api.get("/api/inventory/k1");
        assertThat(stock.json().get("quantity").asInt()).isEqualTo(10);
        assertThat(stock.json().get("reservedQuantity").asInt()).isEqualTo(3);
        assertThat(stock.json().get("available").asInt()).isEqualTo(7);
    }

    @Test
    void shippingDeductsStockAndCompletingClosesOrder() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k2", 10, "99.00");
        String orderId = api.post("/api/orders", order("u1", "k2", 2)).text("id");

        assertThat(api.post("/api/orders/" + orderId + "/confirm").text("status")).isEqualTo("CONFIRMED");
        assertThat(api.post("/api/orders/" + orderId + "/pay").text("status")).isEqualTo("PAID");

        HttpApi.Response shipped = api.post("/api/orders/" + orderId + "/ship");
        assertThat(shipped.text("status")).isEqualTo("SHIPPED");
        HttpApi.Response stock = api.get("/api/inventory/k2");
        assertThat(stock.json().get("quantity").asInt()).isEqualTo(8);
        assertThat(stock.json().get("reservedQuantity").asInt()).isZero();

        assertThat(api.post("/api/orders/" + orderId + "/complete").text("status")).isEqualTo("COMPLETED");
    }

    @Test
    void cancelReturnsReservedStock() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k3", 10, "19.90");
        String orderId = api.post("/api/orders", order("u1", "k3", 4)).text("id");

        HttpApi.Response cancelled = api.post("/api/orders/" + orderId + "/cancel");

        assertThat(cancelled.text("status")).isEqualTo("CANCELLED");
        HttpApi.Response stock = api.get("/api/inventory/k3");
        assertThat(stock.json().get("reservedQuantity").asInt()).isZero();
        assertThat(stock.json().get("available").asInt()).isEqualTo(10);
    }

    @Test
    void insufficientStockRejectsWholeOrder() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k4", 1, "19.90");

        HttpApi.Response response = api.post("/api/orders", order("u1", "k4", 2));

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.text("detail")).contains("库存不足").contains("需要 2").contains("可用 1");
        assertThat(api.get("/api/inventory/k4").json().get("reservedQuantity").asInt()).isZero();
    }

    @Test
    void unknownProductAndUserReturn404() {
        HttpApi api = new HttpApi(port);

        assertThat(api.post("/api/orders", order("u1", "no-such-product", 1)).status()).isEqualTo(404);

        createProduct(api, "k5", 5, "19.90");
        assertThat(api.post("/api/orders", order("no-such-user", "k5", 1)).status()).isEqualTo(404);
    }

    @Test
    void zeroQuantityIsRejectedBeforeTouchingDomain() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k6", 5, "19.90");

        HttpApi.Response response = api.post("/api/orders", order("u1", "k6", 0));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("detail")).isEqualTo("请求参数校验未通过");
        assertThat(response.json().get("errors").toString()).contains("数量必须为正数");
    }

    @Test
    void searchFiltersByUser() {
        HttpApi api = new HttpApi(port);
        createProduct(api, "k7", 5, "9.90");
        api.post("/api/orders", order("u2", "k7", 1));

        HttpApi.Response page = api.get("/api/orders?userId=u2&page=1&size=10");

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.json().get("total").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(page.json().get("items").get(0).get("userId").asString()).isEqualTo("u2");
    }

    private void createProduct(HttpApi api, String productId, int quantity, String price) {
        HttpApi.Response created = api.post("/api/inventory", """
                {"productId":"%s","productName":"商品-%s","unitPrice":%s,"quantity":%d}"""
                .formatted(productId, productId, price, quantity));
        assertThat(created.status()).as("创建库存失败：%s", created.body()).isEqualTo(201);
    }

    private String order(String userId, String productId, int quantity) {
        return """
                {"userId":"%s","shippingAddress":%s,"items":[{"productId":"%s","quantity":%d}]}"""
                .formatted(userId, ADDRESS, productId, quantity);
    }
}
