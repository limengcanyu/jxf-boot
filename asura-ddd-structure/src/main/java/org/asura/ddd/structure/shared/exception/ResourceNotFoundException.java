package org.asura.ddd.structure.shared.exception;

/** 请求的资源不存在，对应 404。 */
public class ResourceNotFoundException extends DomainException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
