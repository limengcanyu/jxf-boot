package org.asura.mongodb.web;

import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一异常出口，统一用 {@link ProblemDetail}（RFC 9457）表达。
 *
 * <p>整改前这个模块<b>没有任何出口</b>：{@code ProductNotFoundException} 靠 {@code @ResponseStatus}
 * 变成 404，其余全是 {@code IllegalArgumentException} / {@code IllegalStateException}，
 * 一律落到 Spring 默认的 500。真机实测 7 条业务错误（价格 0、负库存、源不存在、目标不存在、
 * 库存不足、数量 0、源=目标）**全部回 500**，前端只能显示"服务器错误"，日志里还得靠堆栈猜是哪一条。
 *
 * <p>这里的分工是"谁的错谁背"：
 * <ul>
 *   <li>400 —— 请求参数本身不成立（数量 ≤ 0、源目标相同、价格 ≤ 0、库存为负、名称为空）；</li>
 *   <li>404 —— 引用的商品不存在（查详情、转移的源或目标）；</li>
 *   <li>409 —— 当前状态不允许这次操作（库存不足、乐观锁版本冲突、库存相加溢出），重试前得先改数据；</li>
 *   <li>500 —— 真的没预料到（连接断了、驱动炸了），只回一句通用话术，堆栈只进日志。</li>
 * </ul>
 *
 * <p>{@code application.yml} 里打开了 {@code spring.mvc.problemdetails.enabled}，所以
 * 框架自己产生的 400/404（缺参、路径不存在）也是同一套 ProblemDetail 结构，客户端不用分辨两种格式。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleNotFound(ProductNotFoundException e) {
        log.warn("商品不存在: {}", e.getMessage());
        return detail(HttpStatus.NOT_FOUND, "商品不存在", e.getMessage());
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ProblemDetail handleInsufficientStock(InsufficientStockException e) {
        log.warn("库存不足: {}", e.getMessage());
        return detail(HttpStatus.CONFLICT, "库存不足", e.getMessage());
    }

    /**
     * 乐观锁冲突：两个请求读到同一版本、都尝试写入，后到的那个被 {@code @Version} 挡下。
     *
     * <p>这不是"服务器坏了"——数据没被覆盖，调用方重试即可（或者由客户端拉最新版本再算）。
     * 真机 12 并发转移同一对商品实测：3 个 200、9 个 500，数据是对的，但那 9 个客户端
     * 全被引导去"联系运维"，而实际只需要重试。
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException e) {
        log.warn("乐观锁冲突，可重试: {}", e.getMessage());
        return detail(HttpStatus.CONFLICT, "并发更新冲突",
                "商品已被其他请求修改，请读取最新数据后重试");
    }

    /** 库存相加溢出 {@code Math.addExact}：请求数量本身把库存顶出了 int 范围。 */
    @ExceptionHandler(ArithmeticException.class)
    public ProblemDetail handleOverflow(ArithmeticException e) {
        log.warn("数值溢出: {}", e.getMessage());
        return detail(HttpStatus.CONFLICT, "库存溢出", "库存数量超出可表示范围，请核对转移数量");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        log.warn("参数不合法: {}", e.getMessage());
        return detail(HttpStatus.BAD_REQUEST, "参数不合法", e.getMessage());
    }

    // 用 RuntimeException 而不是 Exception：Spring 自己的 404（NoResourceFoundException）、
    // 405（HttpRequestMethodNotSupportedException）继承的是 ServletException，
    // 收进来会把"路径写错"变成 500。带 ErrorResponse 的异常保留它自己的状态码。
    @ExceptionHandler(RuntimeException.class)
    public ProblemDetail handleUnexpected(RuntimeException e) {
        if (e instanceof ErrorResponse errorResponse) {
            return errorResponse.getBody();
        }
        log.error("未预期的异常", e);
        return detail(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误", "请稍后重试");
    }

    private ProblemDetail detail(HttpStatus status, String title, String message) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
        problem.setTitle(title);
        return problem;
    }
}