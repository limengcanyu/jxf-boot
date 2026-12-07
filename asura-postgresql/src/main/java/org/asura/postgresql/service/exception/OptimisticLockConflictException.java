package org.asura.postgresql.service.exception;

/**
 * 乐观锁冲突：读到的版本号已被别人改掉。REST 层映射为 409，客户端拿到后重新读取再提交。
 */
public class OptimisticLockConflictException extends RuntimeException {

    public OptimisticLockConflictException(Long id, int expectedVersion) {
        super("数据已被修改，请刷新后重试: id=" + id + ", 期望版本=" + expectedVersion);
    }
}