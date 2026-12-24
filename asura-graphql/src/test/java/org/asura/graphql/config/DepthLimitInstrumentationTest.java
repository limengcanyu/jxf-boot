package org.asura.graphql.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.language.Definition;
import graphql.language.Document;
import graphql.language.FragmentDefinition;
import graphql.language.OperationDefinition;
import graphql.parser.Parser;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;

/**
 * 自省判定：判错一端的后果不对称。
 *
 * <p>把业务查询误判成自省 → 上限放宽到 20，防护变弱但查询还能跑；
 * 把自省查询漏判成业务查询 → GraphiQL 打开就是 {@code maximum query depth exceeded 13 > 8}，
 * schema 面板全空。所以这里逐条钉住"什么算自省"。
 */
class DepthLimitInstrumentationTest {

    @Test
    @DisplayName("普通业务查询不算自省：authors.books 这种自引用查询必须照旧受 8 层限制")
    void businessQueryIsNotIntrospection() {
        assertThat(isIntrospection("{ authors { books { author { name } } } }")).isFalse();
    }

    @Test
    @DisplayName("顶层 __schema 算自省")
    void schemaQueryIsIntrospection() {
        assertThat(isIntrospection("{ __schema { queryType { name } types { name } } }")).isTrue();
    }

    @Test
    @DisplayName("顶层只查元字段才算自省：纯 __type / 纯 __typename 都算")
    void metaFieldsAreIntrospection() {
        assertThat(isIntrospection("{ __type(name: \"Book\") { name } }")).isTrue();
        assertThat(isIntrospection("{ __typename }")).isTrue();
    }

    @Test
    @DisplayName("业务查询里混一个 __typename 不能算自省：客户端默认就会加它，否则深度限制形同虚设")
    void businessQueryWithTypenameStaysStrict() {
        // 真实教训：Apollo / urql 每次请求都会自动补 __typename，判定若是"含有元字段"，
        // 一份 9 层的查询就能拿自省的 20 层预算跑完（实测返回几十 KB 数据）
        assertThat(isIntrospection("{ authors { books { author { name } } } __typename }")).isFalse();
        assertThat(isIntrospection("{ __typename authors { name } }")).isFalse();
    }

    @Test
    @DisplayName("自省与业务混在顶层也按业务档：__schema 不能给同一次请求里的业务字段开后门")
    void mixedIntrospectionAndBusinessStaysStrict() {
        assertThat(isIntrospection("{ __schema { queryType { name } } authors { name } }")).isFalse();
    }

    @Test
    @DisplayName("自省藏在具名 fragment 里也要认出来")
    void fragmentSpreadIsFollowed() {
        assertThat(isIntrospection("""
                query Q { ...Intro }
                fragment Intro on Query { __schema { types { name } } }
                """)).isTrue();
    }

    @Test
    @DisplayName("自省藏在 inline fragment 里也要认出来")
    void inlineFragmentIsFollowed() {
        assertThat(isIntrospection("{ ... on Query { __schema { types { name } } } }")).isTrue();
    }

    @Test
    @DisplayName("inline fragment 套娃超过 4 层也算业务查询：深度不递增就会一路跟到底，把自省上限开后门")
    void deeplyNestedInlineFragmentsAreNotIntrospection() {
        assertThat(isIntrospection("""
                { ... on Query { ... on Query { ... on Query { ... on Query { ... on Query {
                    ... on Query { __schema { types { name } } }
                } } } } } }
                """)).isFalse();
    }

    @Test
    @DisplayName("恰好用满 4 层 fragment 仍按自省处理：上限是「超过 4 层才停」，不是「到第 4 层就停」")
    void fourNestedInlineFragmentsAreStillIntrospection() {
        assertThat(isIntrospection("""
                { ... on Query { ... on Query { ... on Query { ... on Query {
                    __schema { types { name } }
                } } } } }
                """)).isTrue();
    }

    @Test
    @DisplayName("fragment 找不到、套娃超过 4 层、没传 operation 都按业务查询处理")
    void unknownOrTooDeepFragmentFallsBackToStrictLimit() {
        assertThat(isIntrospection("query Q { ...Missing }")).isFalse();
        assertThat(isIntrospection("""
                query Q { ...F1 }
                fragment F1 on Query { ...F2 }
                fragment F2 on Query { ...F3 }
                fragment F3 on Query { ...F4 }
                fragment F4 on Query { ...F5 }
                fragment F5 on Query { __schema { types { name } } }
                """)).isFalse();
        assertThat(DepthLimitInstrumentation.isIntrospection(null, Map.of())).isFalse();
    }

    @Test
    @DisplayName("fragment / inline fragment 里没有元字段时不算自省，不能因为包了一层就放宽上限")
    void fragmentsWithoutMetaFieldStayStrict() {
        assertThat(isIntrospection("query Q { ...F } fragment F on Query { authors { name } }")).isFalse();
        assertThat(isIntrospection("{ ... on Query { authors { name } } }")).isFalse();
        assertThat(DepthLimitInstrumentation.allMetaFields(null, Map.of(), 0)).isFalse();
    }

    @Test
    @DisplayName("真跑一次执行：超限被中止且错误带 QUERY_TOO_DEEP")
    void abortsDeepQueryWithCode() {
        GraphQL graph = GraphQL.newGraphQL(schema())
                .instrumentation(new DepthLimitInstrumentation(3, 20))
                .build();

        ExecutionResult result = graph.execute("{ self { self { self { self { name } } } } }");

        assertThat(result.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.getMessage()).contains("maximum query depth");
            assertThat(error.getExtensions()).containsEntry("code", "QUERY_TOO_DEEP");
        });
        assertThat((Object) result.getData()).isNull();
    }

    @Test
    @DisplayName("真跑一次执行：同一个上限下自省查询照常返回，业务查询照常被拦")
    void introspectionBypassesStrictLimit() {
        // 上限压到 1：任何带一层的业务查询都过不去，只有自省能活
        GraphQL graph = GraphQL.newGraphQL(schema())
                .instrumentation(new DepthLimitInstrumentation(1, 20))
                .build();

        ExecutionResult introspection = graph.execute("{ __schema { queryType { name } } }");
        assertThat(introspection.getErrors()).isEmpty();
        assertThat((Object) introspection.getData()).isNotNull();

        ExecutionResult business = graph.execute("{ self { name } }");
        assertThat(business.getErrors()).singleElement()
                .satisfies(error -> assertThat(error.getExtensions()).containsEntry("code", "QUERY_TOO_DEEP"));

        // 这行就是绕过手法：业务查询 + 顶层 __typename。修之前它会用自省预算跑过去
        ExecutionResult withTypename = graph.execute("{ self { self { name } } __typename }");
        assertThat(withTypename.getErrors()).singleElement()
                .satisfies(error -> assertThat(error.getExtensions()).containsEntry("code", "QUERY_TOO_DEEP"));
        assertThat((Object) withTypename.getData()).isNull();
    }

    /** 最小自引用 schema：{@code Query.self: Query}，用来造深查询而不牵扯业务代码。 */
    private static GraphQLSchema schema() {
        TypeDefinitionRegistry registry = new SchemaParser().parse("""
                type Query { self: Query, name: String }
                """);
        return new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.newRuntimeWiring()
                .type("Query", wiring -> wiring
                        .dataFetcher("self", environment -> new Object())
                        .dataFetcher("name", environment -> "leaf"))
                .build());
    }

    private static boolean isIntrospection(String query) {
        Document document = new Parser().parseDocument(query);
        OperationDefinition operation = document.getDefinitionsOfType(OperationDefinition.class).get(0);
        Map<String, FragmentDefinition> fragments = document.getDefinitionsOfType(FragmentDefinition.class).stream()
                .collect(Collectors.toMap(FragmentDefinition::getName, Function.identity()));
        return DepthLimitInstrumentation.isIntrospection(operation, fragments);
    }

    @Test
    @DisplayName("解析出来的文档里确实有 OperationDefinition，别让上面的断言空跑")
    void parserProducesOperation() {
        Document document = new Parser().parseDocument("{ __schema { queryType { name } } }");
        assertThat(document.getDefinitions()).extracting(Definition::getClass)
                .contains(OperationDefinition.class);
    }
}