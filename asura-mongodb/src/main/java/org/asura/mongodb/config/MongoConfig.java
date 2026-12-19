package org.asura.mongodb.config;

import org.asura.mongodb.converter.BigDecimalToDecimal128Converter;
import org.asura.mongodb.converter.Decimal128ToBigDecimalConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.convert.DefaultMongoTypeMapper;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

import java.util.List;

/**
 * MongoDB 基础配置。
 *
 * <p>两件事必须在这里做，否则会踩坑：</p>
 * <ol>
 *   <li><b>不写 {@code _class}</b>：Spring Data 默认给每个文档塞一个 {@code _class} 字段记录类型，
 *       好处是多态反序列化，坏处是脏数据、跨语言读写要额外处理。这里用
 *       {@code DefaultMongoTypeMapper(null)} 关掉；确实需要多态时，再按集合单独开启。</li>
 *   <li><b>BigDecimal ↔ Decimal128</b>：MongoDB 没有 BigDecimal，默认会被写成 String，
 *       金额场景必须显式转 Decimal128。</li>
 * </ol>
 *
 * <p>注意：这里不再继承 {@code AbstractMongoClientConfiguration}。Boot 已经自动配置了 MongoClient，
 * 再继承一份会把数据库名/连接参数夺走（原模块就是 {@code getDatabaseName()} 返回空串，等于自废）。</p>
 */
@Configuration
public class MongoConfig {

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return new MongoCustomConversions(List.of(
                new BigDecimalToDecimal128Converter(),
                new Decimal128ToBigDecimalConverter()));
    }

    /**
     * 自定义转换器：关掉 {@code _class}、注册金额转换。
     * Boot 的 MongoTemplate 会优先使用容器里的 MongoConverter。
     */
    @Bean
    public MappingMongoConverter mappingMongoConverter(MongoDatabaseFactory factory,
                                                       MongoMappingContext mappingContext,
                                                       MongoCustomConversions conversions) {
        MappingMongoConverter converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, mappingContext);
        converter.setCustomConversions(conversions);
        converter.setTypeMapper(new DefaultMongoTypeMapper(null));
        converter.afterPropertiesSet();
        return converter;
    }

    /** 事务管理器：只有副本集/分片集群可用，单节点会抛 "Transaction numbers are only allowed on a replica set"。 */
    @Bean
    public MongoTransactionManager transactionManager(MongoDatabaseFactory factory) {
        return new MongoTransactionManager(factory);
    }
}