package org.asura.batch.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 请求的 job 名不在容器里注册的 Job bean 中。
 */
public class JobNotFoundException extends ApiException {

    public JobNotFoundException(String jobName) {
        super(HttpStatus.NOT_FOUND, "job 不存在：" + jobName);
    }
}
