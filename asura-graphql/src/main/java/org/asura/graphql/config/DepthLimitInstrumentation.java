package org.asura.graphql.config;

import java.util.List;
import java.util.Map;

import graphql.ErrorType;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;

/**
 * 带自省豁免的查询深度限制。
 *
 * <p>直接挂 {@code new MaxQueryDepthInstrumentation(8)} 会连工具本身一起挡死：GraphiQL 打开页面第一件事
 * 就是发标准 IntrospectionQuery（{@code __schema { types { fields { type { ofType ... } } } } }），
 * 这个文档的深度是 13，超过业务上限 8，于是 UI 拿到的是 {@code maximum query depth exceeded 13 > 8}，
 * schema 面板全空——服务端日志一切正常，只有站在浏览器里的人看得见。
 *
 * <p>所以按操作分两档：普通业务查询用严格上限，只查元字段（以 {@code __} 开头，如 {@code __schema}、
 * {@code __type}）的自省查询用更宽松的上限。自省不会进业务 DataFetcher，不必和业务查询抢同一个预算，
 * 但也不能干脆不限——{@code ofType { ofType { ofType ... } }} 一样能被写深。
 *
 * <p>另外把中止异常的 {@code extensions.code} 补成 {@code QUERY_TOO_DEEP}：模块里其余错误都带 code，
 * 客户端按 code 分支，只有深度超限这条露出的是骨架 {@code classification: ExecutionAborted}，
 * 前端只能去匹配英文报错文本。
 */
public class DepthLimitInstrumentation extends SimplePerformantInstrumentation {

    /** 深度超限错误码，与 {@code GraphQlExceptionResolver} 里的业务错误码同一套契约。 */
    public static final String QUERY_TOO_DEEP = "QUERY_TOO_DEEP";

    /** 沿 fragment 往下找元字段的最多层数，防止恶意文档靠 fragment 套娃把这里变成递归炸弹。 */
    private static final int MAX_FRAGMENT_LOOKUP_DEPTH = 4;

    private final MaxQueryDepthInstrumentation businessLimiter;

    private final MaxQueryDepthInstrumentation introspectionLimiter;

    public DepthLimitInstrumentation(int maxQueryDepth, int introspectionMaxQueryDepth) {
        this.businessLimiter = new MaxQueryDepthInstrumentation(maxQueryDepth);
        this.introspectionLimiter = new MaxQueryDepthInstrumentation(introspectionMaxQueryDepth);
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(
            InstrumentationExecuteOperationParameters parameters, InstrumentationState state) {
        ExecutionContext context = parameters.getExecutionContext();
        Instrumentation limiter = isIntrospection(context.getOperationDefinition(), context.getFragmentsByName())
                ? introspectionLimiter
                : businessLimiter;
        try {
            // MaxQueryDepthInstrumentation 在超限时是同步抛 AbortExecutionException，所以这里能接住
            return limiter.beginExecuteOperation(parameters, state);
        } catch (AbortExecutionException abort) {
            throw withCode(abort);
        }
    }

    /** 操作的顶层选择里出现元字段即视为自省查询。 */
    static boolean isIntrospection(OperationDefinition operation, Map<String, FragmentDefinition> fragments) {
        if (operation == null) {
            return false;
        }
        return containsMetaField(operation.getSelectionSet(), fragments, 0);
    }

    static boolean containsMetaField(SelectionSet selectionSet, Map<String, FragmentDefinition> fragments,
            int depth) {
        if (selectionSet == null || depth > MAX_FRAGMENT_LOOKUP_DEPTH) {
            return false;
        }
        for (Selection<?> selection : selectionSet.getSelections()) {
            if (selection instanceof Field field && field.getName().startsWith("__")) {
                return true;
            }
            if (selection instanceof InlineFragment inline
                    && containsMetaField(inline.getSelectionSet(), fragments, depth + 1)) {
                return true;
            }
            if (selection instanceof FragmentSpread spread) {
                FragmentDefinition fragment = fragments.get(spread.getName());
                if (fragment != null && containsMetaField(fragment.getSelectionSet(), fragments, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static AbortExecutionException withCode(AbortExecutionException abort) {
        GraphQLError error = GraphqlErrorBuilder.newError()
                .message(abort.getMessage())
                .errorType(ErrorType.ExecutionAborted)
                .extensions(Map.of("code", QUERY_TOO_DEEP))
                .build();
        return new AbortExecutionException(List.of(error));
    }
}