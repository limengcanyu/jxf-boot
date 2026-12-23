package org.asura.restful.service.impl;

import org.asura.restful.dto.request.OrderCreateRequest;
import org.asura.restful.dto.response.OrderResponse;
import org.asura.restful.dto.response.PageResponse;
import org.asura.restful.entity.Order;
import org.asura.restful.exception.BusinessException;
import org.asura.restful.service.OrderService;
import org.asura.restful.util.PageSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 订单内存存储 + 状态机。演示用，没有数据库 */
@Service
public class OrderServiceImpl implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);

    /** 订单号里嵌日期，方便人工排查 */
    private static final DateTimeFormatter ORDER_NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final Map<String, Order> orderStorage = new ConcurrentHashMap<>();

    /** 当天流水号。原来用 {@code System.currentTimeMillis() + new Random()}，
     * 同一毫秒内两次创建有几率撞号，这里改成单调递增 */
    private final AtomicInteger sequence = new AtomicInteger();
    private volatile LocalDate sequenceDate = LocalDate.now();

    private static final Map<Integer, String> STATUS_DESC = Map.of(
            0, "待支付",
            1, "已支付",
            2, "已发货",
            3, "已完成",
            -1, "已取消");

    /**
     * 允许的状态流转：待支付 → 已支付/已取消，已支付 → 已发货/已取消，已发货 → 已完成。
     *
     * <p>整改前只挡了"终态不能再改"，中间状态之间任意跳跃都放行：待支付能直接跳成已完成
     * （跳过支付与发货，等于凭空造出一笔已履约订单），已发货还能退回已支付或待支付
     * （货物已经出库，状态却回到收钱之前）。这里用白名单把每条边写清楚。
     *
     * <p>已发货之后不允许取消：真实业务里那是"退货/拒收"流程，会生成逆向单据，
     * 不是在原单上抹掉。本示例不建模逆向单据，所以这条边不开。
     */
    private static final Map<Integer, Set<Integer>> ALLOWED_TRANSITIONS = Map.of(
            0, Set.of(1, -1),
            1, Set.of(2, -1),
            2, Set.of(3));

    @Override
    public OrderResponse createOrder(OrderCreateRequest request) {
        log.info("创建订单: userId={}, amount={}", request.getUserId(), request.getTotalAmount());

        LocalDateTime now = LocalDateTime.now();
        Order order = Order.builder()
                .id(UUID.randomUUID().toString())
                .userId(request.getUserId())
                .orderNo(nextOrderNo())
                .totalAmount(request.getTotalAmount())
                .status(0)
                .remark(request.getRemark())
                .createdAt(now)
                .updatedAt(now)
                .build();

        orderStorage.put(order.getId(), order);
        log.info("订单创建成功: id={}, orderNo={}", order.getId(), order.getOrderNo());
        return toResponse(order);
    }

    @Override
    public OrderResponse getOrderById(String id) {
        log.debug("查询订单: id={}", id);
        return snapshot(find(id));
    }

    @Override
    public PageResponse<OrderResponse> listOrders(int page, int size, String sortBy, String sortDir) {
        log.debug("查询订单列表: page={}, size={}, sortBy={}, sortDir={}", page, size, sortBy, sortDir);

        List<Order> orders = new ArrayList<>(orderStorage.values());
        orders.sort(comparator(sortBy, sortDir));

        List<OrderResponse> rows = PageSupport.slice(orders, page, size).stream()
                .map(this::snapshot)
                .toList();
        return PageResponse.of(rows, page, size, orders.size());
    }

    @Override
    public OrderResponse updateOrder(String id, Integer status) {
        log.info("更新订单状态: id={}, status={}", id, status);
        Order order = find(id);

        // status 可能是 null：PATCH /orders/{id}/status?status= 传空串时，Spring 把空串转成
        // null 交给这里。Map.of() 的 containsKey(null) 会直接抛 NPE，变成 500
        if (status == null || !STATUS_DESC.containsKey(status)) {
            throw BusinessException.badRequest("无效的订单状态");
        }
        // 读当前状态 → 查白名单 → 写新状态必须是一个原子动作。原来三步各自独立，
        // 16 个并发请求同时打同一张待支付订单时，真实端口实测有 8~10 个返回 200，
        // 其中一半是「已支付」一半是「已取消」——支付和取消本应互斥，客户端却各拿到一个 200。
        // 锁加在订单对象上：同一张单据串行流转，不同订单互不阻塞。
        synchronized (order) {
            int current = order.getStatus();
            if (current == status) {
            // 重复提交同一个状态视为幂等成功，不报错：调用方重试不该失败
                return toResponse(order);
            }
            Set<Integer> next = ALLOWED_TRANSITIONS.get(current);
            if (next == null) {
                // 已完成 / 已取消
                throw BusinessException.badRequest("订单状态不允许修改");
            }
            if (!next.contains(status)) {
                throw BusinessException.badRequest(
                        "不允许从「" + STATUS_DESC.get(current) + "」变更为「" + STATUS_DESC.get(status) + "」");
            }

            order.setStatus(status);
            order.setUpdatedAt(LocalDateTime.now());
            log.info("订单状态更新成功: id={}, status={}", id, status);
            return toResponse(order);
        }
    }

    @Override
    public void deleteOrder(String id) {
        log.info("删除订单: id={}", id);
        if (orderStorage.remove(id) == null) {
            throw BusinessException.notFound("订单不存在");
        }
        log.info("订单删除成功: id={}", id);
    }

    private Order find(String id) {
        Order order = orderStorage.get(id);
        if (order == null) {
            throw BusinessException.notFound("订单不存在");
        }
        return order;
    }

    /**
     * 排序：按白名单字段，未知字段回落到创建时间；方向由 sortDir 统一决定。
     *
     * <p>原来是一串 {@code if ("orderNo".equals(sortBy)) ...}，两个 service 各写一遍。
     * 注意基准比较器必须是**正序**，再由 sortDir 翻转——写成"默认分支已倒序、再翻转"的话，
     * {@code ?sortBy=xxx&sortDir=asc} 会得到与改动前相反的结果。
     */
    /**
     * 排序白名单。未知字段直接 400，不再静默回落成 createdAt（原因见 {@code UserServiceImpl#comparator}）。
     */
    private Comparator<Order> comparator(String sortBy, String sortDir) {
        Comparator<Order> by = switch (sortBy == null ? "" : sortBy) {
            case "" -> Comparator.comparing(Order::getCreatedAt);
            case "orderNo" -> Comparator.comparing(Order::getOrderNo);
            case "status" -> Comparator.comparing(Order::getStatus);
            case "totalAmount" -> Comparator.comparing(Order::getTotalAmount);
            default -> throw BusinessException.badRequest(
                    "不支持的排序字段: " + sortBy + "，可选 createdAt、orderNo、status、totalAmount");
        };
        return "asc".equalsIgnoreCase(sortDir) ? by : by.reversed();
    }

    /** 在对象锁内取快照：status 与 updatedAt 是两个字段，不加锁可能读出新状态配旧时间 */
    private OrderResponse snapshot(Order order) {
        synchronized (order) {
            return toResponse(order);
        }
    }

    private OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getUserId(),
                order.getOrderNo(),
                order.getTotalAmount(),
                order.getStatus(),
                STATUS_DESC.get(order.getStatus()),
                order.getRemark(),
                order.getCreatedAt(),
                order.getUpdatedAt());
    }

    /** 形如 ORD20261211000001，跨天流水号归零 */
    private String nextOrderNo() {
        LocalDate today = LocalDate.now();
        synchronized (this) {
            if (!today.equals(sequenceDate)) {
                sequenceDate = today;
                sequence.set(0);
            }
            return "ORD" + today.format(ORDER_NO_DATE) + String.format("%06d", sequence.incrementAndGet());
        }
    }
}
