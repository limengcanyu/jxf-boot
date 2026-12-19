package org.asura.graphql.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.graphql.controller.dto.AddBookInput;
import org.asura.graphql.domain.Book;
import org.asura.graphql.service.LibraryService;
import org.asura.graphql.service.dto.AddBookCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 写入口：input → Command 的转换只在这一层。
 *
 * <p>{@code input == null} 这条必须单独钉住：schema 里 {@code addBook(input: AddBookInput!)} 的感叹号
 * 只能拦住"客户端没传 input"，拦不住"传了 input 但整个对象是 null"的内部调用；
 * 不拦就会在解构 input 时抛 NPE，错误码变成 INTERNAL_ERROR，用户以为服务挂了。
 */
class LibraryMutationControllerTest {

    private LibraryService service;
    private LibraryMutationController controller;

    @BeforeEach
    void setUp() {
        service = mock(LibraryService.class);
        controller = new LibraryMutationController(service);
    }

    @Test
    @DisplayName("input 为 null 直接拒绝，且不再往下调用服务层")
    void rejectsNullInput() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> controller.addBook(null))
                .withMessageContaining("input 不能为空");

        verify(service, never()).addBook(any());
    }

    @Test
    @DisplayName("字段按位置映射：四个值互不相同，写错顺序立刻暴露")
    void mapsFieldsInOrder() {
        Book saved = new Book("b-1", "寒冬夜行人", "a2", 1979, 2600);
        when(service.addBook(any())).thenReturn(saved);

        Book result = controller.addBook(new AddBookInput("寒冬夜行人", "a2", 1979, 2600));

        assertThat(result).isSameAs(saved);
        ArgumentCaptor<AddBookCommand> captor = ArgumentCaptor.forClass(AddBookCommand.class);
        verify(service).addBook(captor.capture());
        AddBookCommand command = captor.getValue();
        assertThat(command.title()).isEqualTo("寒冬夜行人");
        assertThat(command.authorId()).isEqualTo("a2");
        assertThat(command.year()).isEqualTo(1979);
        assertThat(command.priceCents()).isEqualTo(2600);
    }

    @Test
    @DisplayName("价格单位是分，控制器不做任何换算")
    void keepsPriceInCents() {
        when(service.addBook(any())).thenReturn(new Book("b-2", "书", "a1", 2000, 99));

        controller.addBook(new AddBookInput("书", "a1", 2000, 99));

        ArgumentCaptor<AddBookCommand> captor = ArgumentCaptor.forClass(AddBookCommand.class);
        verify(service).addBook(captor.capture());
        assertThat(captor.getValue().priceCents()).isEqualTo(99);
    }

    @Test
    @DisplayName("服务层的异常原样冒出去，交给 GraphQlExceptionResolver 翻译")
    void doesNotSwallowServiceErrors() {
        when(service.addBook(any())).thenThrow(new IllegalStateException("仓储炸了"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> controller.addBook(new AddBookInput("书", "a1", 2000, 99)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("仓储炸了");
    }
}