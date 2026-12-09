package org.asura.graphql.config;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.repository.InMemoryAuthorRepository;
import org.asura.graphql.repository.InMemoryBookRepository;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 种子数据：3 位作者 8 本书。
 *
 * <p>做成 {@link ApplicationRunner} 而不是构造函数里塞数据，是为了让仓储保持"纯存储"，
 * 换成一个真数据库时这个类可以直接删掉。写之前判断是否已有数据，保证多次执行幂等。
 */
@Configuration(proxyBeanMethods = false)
public class LibrarySeedData {

    @Bean
    ApplicationRunner seedLibrary(InMemoryAuthorRepository authorRepository,
                                  InMemoryBookRepository bookRepository) {
        return args -> {
            if (authorRepository.count() > 0) {
                return;
            }
            authorRepository.save(new Author("a1", "伊塔洛·卡尔维诺", "意大利"));
            authorRepository.save(new Author("a2", "豪尔赫·路易斯·博尔赫斯", "阿根廷"));
            authorRepository.save(new Author("a3", "张爱玲", "中国"));

            bookRepository.save(new Book("b1", "看不见的城市", "a1", 1972, 4500));
            bookRepository.save(new Book("b2", "如果在冬夜，一个旅人", "a1", 1979, 5200));
            bookRepository.save(new Book("b3", "树上的男爵", "a1", 1957, 3800));
            bookRepository.save(new Book("b4", "小径分岔的花园", "a2", 1941, 3200));
            bookRepository.save(new Book("b5", "虚构集", "a2", 1944, 3600));
            bookRepository.save(new Book("b6", "倾城之恋", "a3", 1943, 2800));
            bookRepository.save(new Book("b7", "金锁记", "a3", 1943, 2600));
            bookRepository.save(new Book("b8", "半生缘", "a3", 1948, 3300));
        };
    }
}
