package org.asura.graphql.support.exception;

/** 书籍不存在。 */
public class BookNotFoundException extends GraphQlApiException {

    public BookNotFoundException(String bookId) {
        super("BOOK_NOT_FOUND", "书籍不存在：" + bookId);
    }
}
