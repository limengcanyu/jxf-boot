package org.asura.disruptor.event;

import lombok.Data;

/**
 * 环形缓冲区里的事件。对象会被复用，取到后先覆盖全部字段，不要依赖初始值。
 */
@Data
public class MessageEvent {

    private long id;
    private String type;
    private String payload;
    private long receivedAt;

    public void reset() {
        this.id = 0;
        this.type = null;
        this.payload = null;
        this.receivedAt = 0;
    }
}
