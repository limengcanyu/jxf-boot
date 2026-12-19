package org.asura.batch.domain;

/**
 * 一条待导入的人员记录。
 *
 * <p>校验放在构造里而不是 processor 里：CSV 的脏行在读入阶段就会被拦下，
 * Spring Batch 把这一行的异常记为一次 read skip，后面的行继续读——
 * 这正是"跳过策略"要演示的行为。若校验挪到 processor，脏行会走 process skip，计数口径就变了。
 *
 * <p>注意 read skip 的异常类型：{@code FlatFileItemReader} 会把这里抛出的
 * {@code IllegalArgumentException} 包装成 {@code FlatFileParseException}，
 * 所以步骤上要跳过的是后者，只跳过 IllegalArgumentException 不生效。
 */
public record Person(String firstName, String lastName, int age) {

    public Person {
        if (firstName == null || firstName.isBlank()) {
            throw new IllegalArgumentException("firstName 不能为空");
        }
        if (lastName == null || lastName.isBlank()) {
            throw new IllegalArgumentException("lastName 不能为空");
        }
        if (age < 0 || age > 150) {
            throw new IllegalArgumentException("年龄必须在 0 ~ 150 之间，实际：" + age);
        }
    }
}
