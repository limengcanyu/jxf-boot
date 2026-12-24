package org.asura.mongodb.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;
import org.asura.mongodb.domain.Product;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 新建商品请求体自身的契约：白名单、trim 时机、标签归一。
 *
 * <p>这里的断言都盯着"进了服务层之后会怎样"，而不是"注解读起来对不对"——
 * 例如 {@code "  ab  "} 必须被判成 2 个字符，因为 trim 发生在紧凑构造器里、校验读的是访问器。
 */
class CreateProductRequestTest {

    private static List<String> messages(CreateProductRequest request) {
        Validator v = Validation.buildDefaultValidatorFactory().getValidator();
        return v.validate(request).stream()
                .map(it -> it.getPropertyPath() + ":" + it.getMessage())
                .sorted()
                .collect(Collectors.toList());
    }

    @Test
    @DisplayName("白名单：id / version / createdAt 不在 DTO 里，转出来的实体也没有它们")
    void whitelistHasNoServerFields() {
        Product product = new CreateProductRequest("键盘", "外设", new BigDecimal("399.00"), 20, List.of("hot"))
                .toProduct();

        assertThat(product.getId()).isNull();
        assertThat(product.getVersion()).isNull();
        assertThat(product.getName()).isEqualTo("键盘");
        assertThat(product.getCategory()).isEqualTo("外设");
        assertThat(product.getPrice()).isEqualByComparingTo("399.00");
        assertThat(product.getStock()).isEqualTo(20);
        assertThat(product.getTags()).containsExactly("hot");
    }

    @Test
    @DisplayName("trim 发生在校验之前：\"  ab  \" 落库是 2 个字符，不是 6 个")
    void trimHappensBeforeValidation() {
        // 名称 trim 后是 2 个字符：不触发 @Size(max = 200)，但也不该被当成 6 个字符
        CreateProductRequest ok = new CreateProductRequest("  ab  ", "  外设  ",
                new BigDecimal("1.00"), 1, null);

        assertThat(ok.name()).isEqualTo("ab");
        assertThat(ok.category()).isEqualTo("外设");
        assertThat(messages(ok)).isEmpty();
    }

    @Test
    @DisplayName("name 为 null 时归一成 null 而不是空串：空串会绕过 @NotBlank 的语义，落库得到 \"\" 这种值")
    void nullNameStaysNull() {
        CreateProductRequest request = new CreateProductRequest(null, null, new BigDecimal("1.00"), 1, null);

        assertThat(request.name()).isNull();
        assertThat(messages(request)).containsExactly("name:商品名称不能为空");
    }

    @Test
    @DisplayName("全空白的名称 trim 成 null，由 @NotBlank 报「商品名称不能为空」")
    void blankNameBecomesNull() {
        CreateProductRequest request = new CreateProductRequest("    ", null, new BigDecimal("1.00"), 1, null);

        assertThat(request.name()).isNull();
        assertThat(messages(request)).containsExactly("name:商品名称不能为空");
    }

    @Test
    @DisplayName("名称超过 200 个字符被拦（库里是 @Indexed，长名字只会拖慢索引）")
    void nameTooLong() {
        CreateProductRequest request = new CreateProductRequest("z".repeat(201), null,
                new BigDecimal("1.00"), 1, null);

        assertThat(messages(request)).containsExactly("name:商品名称不能超过 200 个字符");
    }

    @Test
    @DisplayName("价格必须给且必须大于 0")
    void priceMustBePositive() {
        assertThat(messages(new CreateProductRequest("键盘", null, null, 1, null)))
                .containsExactly("price:价格不能为空");
        assertThat(messages(new CreateProductRequest("键盘", null, BigDecimal.ZERO, 1, null)))
                .containsExactly("price:价格必须大于 0");
        assertThat(messages(new CreateProductRequest("键盘", null, new BigDecimal("-1"), 1, null)))
                .containsExactly("price:价格必须大于 0");
    }

    @Test
    @DisplayName("库存不能为负（负数库存会让「库存不足」检查永久失效）")
    void stockMustNotBeNegative() {
        assertThat(messages(new CreateProductRequest("键盘", null, new BigDecimal("1"), -1, null)))
                .containsExactly("stock:库存不能为负数");
    }

    @Test
    @DisplayName("标签：null 归一成空列表，null 与空白元素被丢掉，其余 trim")
    void tagsNormalised() {
        CreateProductRequest request = new CreateProductRequest("键盘", null, new BigDecimal("1"), 1,
                java.util.Arrays.asList("  hot  ", null, "   ", "new"));

        assertThat(request.tags()).containsExactly("hot", "new");
        // 落库时是 []，不是 null：findByTagsContaining 与 $unwind 聚合都不必再判空
        assertThat(new CreateProductRequest("键盘", null, new BigDecimal("1"), 1, null).tags()).isEmpty();
    }

    @Test
    @DisplayName("单个标签超过 40 个字符被拦（元素级 @Size 装在泛型上）")
    void tagTooLong() {
        CreateProductRequest request = new CreateProductRequest("键盘", null, new BigDecimal("1"), 1,
                List.of("t".repeat(41)));

        assertThat(messages(request)).containsExactly("tags[0].<list element>:单个标签不能超过 40 个字符");
    }
}