package org.asura.graphql.support.exception;

/** 作者不存在。新增图书、按 authorId 关联时都可能遇到。 */
public class AuthorNotFoundException extends GraphQlApiException {

    public AuthorNotFoundException(String authorId) {
        super("AUTHOR_NOT_FOUND", "作者不存在：" + authorId);
    }
}
