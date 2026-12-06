package org.asura.shardingsphere.utils;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;

/**
 * 雪花 ID 工具（改用 MyBatis-Plus 内置的雪花算法实现）。
 */
public class IDUtils {

    private IDUtils() {
    }

    public static Long generateKey() {
        return IdWorker.getId();
    }
}
