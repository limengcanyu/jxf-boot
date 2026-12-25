package org.asura.shardingsphere.web;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.exception.ConflictException;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.asura.shardingsphere.service.AddressService;
import org.asura.shardingsphere.service.CustomerService;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 四个控制器的 HTTP 契约，与具体规格无关：五个 profile 共用同一套 Web 层。
 */
@WebMvcTest(controllers = {OrderController.class, CustomerController.class, AddressController.class,
        ShardController.class})
@AutoConfigureMockMvc(addFilters = false)
class WebApiTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    OrderService orderService;

    @MockitoBean
    CustomerService customerService;

    @MockitoBean
    AddressService addressService;

    @MockitoBean
    ShardInfoService shardInfoService;

    @Test
    void placeOrderReturns201AndLocation() throws Exception {
        when(orderService.place(any())).thenReturn(order(9L, OrderStatus.CREATED));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"SO-1\",\"userId\":1,\"amount\":2.00}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/9"))
                .andExpect(jsonPath("$.status").value("CREATED"));
    }

    @Test
    void placeOrderRejectsInvalidBody() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"\",\"userId\":0,\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.orderNo").exists())
                .andExpect(jsonPath("$.errors.userId").exists())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void duplicateOrderNoBecomes409() throws Exception {
        when(orderService.place(any())).thenThrow(new ConflictException("订单号已存在：SO-1"));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":\"SO-1\",\"userId\":1,\"amount\":2.00}"))
                .andExpect(status().isConflict());
    }

    @Test
    void getOrderMaps404AndReadsExisting() throws Exception {
        when(orderService.require(9L)).thenReturn(order(9L, OrderStatus.PAID));
        when(orderService.require(10L)).thenThrow(new ResourceNotFoundException("订单不存在：10"));

        mockMvc.perform(get("/api/orders/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        mockMvc.perform(get("/api/orders/10"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("订单不存在：10"));
    }

    @Test
    void listAndCountOrders() throws Exception {
        when(orderService.listByUser(1L)).thenReturn(List.of(order(9L, OrderStatus.CREATED)));
        when(orderService.count()).thenReturn(3L);

        mockMvc.perform(get("/api/orders").param("userId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(9));
        mockMvc.perform(get("/api/orders/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("3"));
    }

    @Test
    void missingUserIdIsClientErrorNotServerError() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("userId")));
    }

    @Test
    void malformedJsonIsClientError() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderNo\":}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void wrongMethodIs405AndListsSupportedMethods() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    void pageCarriesMergedTotal() throws Exception {
        when(orderService.page(1, 2))
                .thenReturn(new PageResult<>(List.of(order(9L, OrderStatus.CREATED)), 5, 1, 2));

        mockMvc.perform(get("/api/orders/page").param("current", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.pages").value(3));
    }

    @Test
    void illegalPagingBecomes400() throws Exception {
        when(orderService.page(0, 10)).thenThrow(new IllegalArgumentException("页码与每页条数都必须为正"));

        mockMvc.perform(get("/api/orders/page").param("current", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("页码与每页条数都必须为正"));
    }

    @Test
    void nonNumericPathIdBecomes400() throws Exception {
        mockMvc.perform(get("/api/orders/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数类型不正确"))
                .andExpect(jsonPath("$.detail").value("参数 id 的值 abc 无法解析为 Long"));
    }

    @Test
    void cancelAndDeleteOrders() throws Exception {
        when(orderService.cancel(9L)).thenReturn(order(9L, OrderStatus.CANCELLED));

        mockMvc.perform(post("/api/orders/9/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(delete("/api/orders/9"))
                .andExpect(status().isNoContent());
        // 2xx 不等于真删了：必须确认服务层被调到，否则删接口退化成空壳也没人发现
        verify(orderService).delete(9L);
    }

    @Test
    void unexpectedFailureIsMaskedAs500() throws Exception {
        when(orderService.count()).thenThrow(new IllegalStateException("数据库挂了"));

        mockMvc.perform(get("/api/orders/count"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title").value("服务器内部错误"))
                // 陌生异常的消息不对外，避免把 SQL / 类名泄露出去
                .andExpect(jsonPath("$.detail").value("请稍后重试"));
    }

    @Test
    void registerCustomerReturns201AndValidatesMobile() throws Exception {
        when(customerService.register(any())).thenReturn(new Customer(4L, "张三", "13800001234"));

        mockMvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"张三\",\"mobile\":\"13800001234\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/customers/4"));
        mockMvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"mobile\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.mobile").exists());
    }

    @Test
    void readCustomersByIdMobileListAndCount() throws Exception {
        Customer customer = new Customer(4L, "张三", "13800001234");
        when(customerService.require(4L)).thenReturn(customer);
        when(customerService.findByMobile("13800001234")).thenReturn(customer);
        when(customerService.findAll()).thenReturn(List.of(customer));
        when(customerService.count()).thenReturn(1L);

        mockMvc.perform(get("/api/customers/4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mobile").value("13800001234"));
        mockMvc.perform(get("/api/customers").param("mobile", "13800001234"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(4));
        mockMvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(4));
        mockMvc.perform(get("/api/customers/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("1"));
    }

    @Test
    void addAddressReturns201AndValidatesDetail() throws Exception {
        when(addressService.add(any())).thenReturn(new Address(6L, 2L, "路 2 号"));

        mockMvc.perform(post("/api/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":2,\"detail\":\"路 2 号\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/addresses/6"));
        mockMvc.perform(post("/api/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":0,\"detail\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.userId").exists())
                .andExpect(jsonPath("$.errors.detail").exists());
    }

    @Test
    void listAddressesAndCount() throws Exception {
        when(addressService.findAll()).thenReturn(List.of(new Address(6L, 2L, "路 2 号")));
        when(addressService.count()).thenReturn(1L);

        mockMvc.perform(get("/api/addresses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].detail").value("路 2 号"));
        mockMvc.perform(get("/api/addresses/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("1"));
    }

    @Test
    void shardInfoDescribesRuleSetDataSourcesAndTables() throws Exception {
        when(shardInfoService.ruleSet()).thenReturn("sharding-databases-tables");
        when(shardInfoService.dataSources()).thenReturn(List.of("ds_0", "ds_1"));
        when(shardInfoService.distribution()).thenReturn(List.of(
                new ShardTableStat("ds_0", "t_order_0", 2L),
                new ShardTableStat("ds_1", "t_order_1", 3L)));

        mockMvc.perform(get("/api/shards/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruleSet").value("sharding-databases-tables"))
                .andExpect(jsonPath("$.dataSources.length()").value(2))
                .andExpect(jsonPath("$.tables[1].rows").value(3));
    }

    private static Order order(Long id, OrderStatus status) {
        return new Order(id, 1L, "SO-" + id, new BigDecimal("2.00"), status,
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
