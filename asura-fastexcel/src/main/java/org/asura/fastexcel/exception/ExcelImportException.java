package org.asura.fastexcel.exception;

/**
 * 导入过程中"用户能自己改"的错误：缺固定列、表头为空、单元格填错、行数超限。
 *
 * <p>为什么不用 {@link IllegalArgumentException}：这个模块的异常处理器会把
 * {@code IllegalArgumentException} 一律当 400 并把消息原样返回给调用方，而底层 POI 的
 * {@code UnsupportedFileFormatException} / {@code EmptyFileException} **也继承自
 * IllegalArgumentException**，消息是英文的 POI 内部描述（"No valid entries or contents found…"）。
 * 只按父类型认，就会把 POI 的内部消息透给用户。这里给"我们自己的、给用户看的"错误一个独立类型，
 * 处理器只认这个类型，其余一律回固定文案。
 */
public class ExcelImportException extends IllegalArgumentException {

    public ExcelImportException(String message) {
        super(message);
    }

    public ExcelImportException(String message, Throwable cause) {
        super(message, cause);
    }
}
