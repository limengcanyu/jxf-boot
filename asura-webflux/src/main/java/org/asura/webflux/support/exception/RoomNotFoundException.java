package org.asura.webflux.support.exception;

/** 机房编号不存在。 */
public class RoomNotFoundException extends RuntimeException {

    public RoomNotFoundException(String roomId) {
        super("机房不存在: " + roomId);
    }
}
