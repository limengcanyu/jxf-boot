package org.asura.basic.validation;

/** 在非 Controller 层（service、定时任务、MQ 消费者）复用 Bean Validation */
public interface BeanValidator {

    /**
     * 校验对象，返回拼接后的错误信息；没有错误时返回空串
     *
     * @param object 待校验对象
     * @param groups 校验分组，不传表示 Default 组
     */
    <T> String validate(T object, Class<?>... groups);
}
