package org.asura.mongodb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.asura.mongodb.domain.Product;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.support.GenericConversionService;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.convert.DefaultMongoTypeMapper;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 三条配置的真实效果。
 *
 * <p>这些 bean 平时只在应用启动时才被创建，单测里没人碰过，于是"金额被写成字符串"
 * 这种问题只能靠连真库的 {@code MongoConversionIT} 才暴露。这里把转换器单独拿出来，
 * 直接断言落库形态：<b>写入的 BSON 里没有 {@code _class}、价格是 Decimal128</b>。</p>
 */
class MongoConfigTest {

    private final MongoConfig config = new MongoConfig();

    private MappingMongoConverter converter() {
        // 复刻 Boot 自动配置的搭法：不塞 simpleTypeHolder 的话，Instant/LocalDate 会被当成实体去解析，
        // 直接抛 "Cannot create PersistentEntity for 'java.time.Instant'"（模块内注入的是 Boot 建好的 context，
        // 自己 new 一个就必须手动补这一句）
        MongoCustomConversions conversions = config.mongoCustomConversions();
        MongoMappingContext mappingContext = new MongoMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        mappingContext.setInitialEntitySet(Set.of(Product.class));
        mappingContext.afterPropertiesSet();
        return config.mappingMongoConverter(mock(MongoDatabaseFactory.class), mappingContext, conversions);
    }

    private static Product product() {
        Product product = new Product("机械键盘", "外设", new BigDecimal("599.00"), 10, List.of("hot", "gaming"));
        product.setId("p-1");
        product.setCreatedAt(Instant.parse("2026-01-02T03:04:05Z"));
        product.setVersion(3L);
        return product;
    }

    @Test
    @DisplayName("注册了双向金额转换：BigDecimal → Decimal128、Decimal128 → BigDecimal")
    void registersBothMoneyConverters() {
        MongoCustomConversions conversions = config.mongoCustomConversions();

        assertThat(conversions.hasCustomWriteTarget(BigDecimal.class, Decimal128.class)).isTrue();
        assertThat(conversions.hasCustomReadTarget(Decimal128.class, BigDecimal.class)).isTrue();

        // 真正走一遍转换链路：注册进 ConversionService 再转，比只看"类型对得上"更硬
        GenericConversionService service = new GenericConversionService();
        conversions.registerConvertersIn(service);
        assertThat(service.convert(new BigDecimal("599.00"), Decimal128.class).bigDecimalValue())
                .isEqualByComparingTo("599.00");
        assertThat(service.convert(Decimal128.parse("1299.99"), BigDecimal.class))
                .isEqualByComparingTo("1299.99");
    }

    @Test
    @DisplayName("转换器写出的文档：无 _class、价格是 Decimal128、时间落成 Date")
    void writesCleanDocument() {
        MappingMongoConverter converter = converter();

        assertThat(converter.getTypeMapper()).isInstanceOf(DefaultMongoTypeMapper.class);
        assertThat(converter.getTypeMapper().isTypeKey("_class")).isFalse();

        Document document = new Document();
        converter.write(product(), document);

        assertThat(document).doesNotContainKey("_class");
        assertThat(document.getString("name")).isEqualTo("机械键盘");
        assertThat(document.get("price")).isInstanceOf(Decimal128.class);
        assertThat(((Decimal128) document.get("price")).bigDecimalValue()).isEqualByComparingTo("599.00");
        assertThat(document.get("createdAt")).isInstanceOf(java.util.Date.class);
        assertThat(document.getList("tags", String.class)).containsExactly("hot", "gaming");
        assertThat(document.get("version")).isEqualTo(3L);
    }

    @Test
    @DisplayName("转换器读回的文档：Decimal128 还原成 BigDecimal，版本号保留")
    void readsDocumentBack() {
        MappingMongoConverter converter = converter();
        Document document = new Document();
        converter.write(product(), document);

        Product restored = converter.read(Product.class, document);

        assertThat(restored.getId()).isEqualTo("p-1");
        assertThat(restored.getName()).isEqualTo("机械键盘");
        assertThat(restored.getPrice()).isInstanceOf(BigDecimal.class).isEqualByComparingTo("599.00");
        assertThat(restored.getCreatedAt()).isEqualTo(Instant.parse("2026-01-02T03:04:05Z"));
        assertThat(restored.getVersion()).isEqualTo(3L);
    }

    @Test
    @DisplayName("事务管理器绑定同一个 MongoDatabaseFactory（否则事务不会真的作用在连接上）")
    void transactionManagerUsesGivenFactory() {
        MongoDatabaseFactory factory = mock(MongoDatabaseFactory.class);

        MongoTransactionManager transactionManager = config.transactionManager(factory);

        assertThat(transactionManager).isNotNull();
        assertThat(ReflectionTestUtils.getField(transactionManager, "databaseFactory")).isSameAs(factory);
    }
}