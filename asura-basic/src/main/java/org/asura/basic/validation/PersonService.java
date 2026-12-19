package org.asura.basic.validation;

/** 演示"service 层自己做校验" */
public interface PersonService {

    /** 保存；校验不通过时返回错误信息，通过时返回成功文案 */
    String save(Person person);
}
