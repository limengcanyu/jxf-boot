package org.asura.mongodb.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.asura.mongodb.domain.Product;

import java.math.BigDecimal;
import java.util.List;

/**
 * 新建商品的请求体：只暴露这五个字段，其余一律进不来。
 *
 * <p><b>为什么不让 {@code @RequestBody Product} 直接进来</b>：实体上有 {@code @Id}、
 * {@code @Version}、{@code createdAt} 三个服务端字段。实测它们都能被客户端写：
 * <ul>
 *   <li>{@code id} —— 被 {@code ProductService#create} 的 {@code setId(null)} 清掉了，没事；</li>
 *   <li>{@code version: 9} —— 没人清。Spring Data 看到非空版本号就当"这是已存在的文档"，
 *       走 update 路径，而 id 已经被清成 null 定位不到，直接抛异常 →
 *       <b>一个字段就让创建接口 500</b>，回的还是「请稍后重试」这种越重试越错的引导；</li>
 *   <li>{@code createdAt} —— 直接落库，商品创建时间可以写成 1999 年，按时间排序/对账全失真。</li>
 * </ul>
 * DTO 定的是白名单：没写进 record 的字段，客户端传了也进不来，不需要一条条去禁。</p>
 *
 * <p><b>trim 放在紧凑构造器里</b>：{@code name} 是 {@code @Indexed} 字段，
 * {@code "  键盘  "} 与 {@code "键盘"} 在索引眼里是两个值。校验读的是访问器，
 * 而访问器返回的是 trim 之后的值，所以 {@code "  ab  "} 的长度按 2 算，不是 6。</p>
 */
public record CreateProductRequest(
        @NotBlank(message = "商品名称不能为空")
        @Size(max = 200, message = "商品名称不能超过 200 个字符")
        String name,

        @Size(max = 64, message = "分类不能超过 64 个字符")
        String category,

        @NotNull(message = "价格不能为空")
        @DecimalMin(value = "0", inclusive = false, message = "价格必须大于 0")
        BigDecimal price,

        @Min(value = 0, message = "库存不能为负数")
        int stock,

        @Size(max = 20, message = "标签不能超过 20 个")
        List<@NotBlank(message = "标签不能为空白") @Size(max = 40, message = "单个标签不能超过 40 个字符")
                String> tags) {

    public CreateProductRequest {
        name = trimToNull(name);
        category = trimToNull(category);
        // null 与空数组合并成空列表：落库时 tags 是 [] 而不是 null，
        // findByTagsContaining 与 $unwind 聚合都不必再判空
        tags = tags == null
                ? List.of()
                : tags.stream().filter(t -> t != null && !t.isBlank()).map(String::trim).toList();
    }

    /** 只带五个业务字段；{@code id}/{@code version}/{@code createdAt} 由实体与服务端决定。 */
    public Product toProduct() {
        return new Product(name, category, price, stock, tags);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}