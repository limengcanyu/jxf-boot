package org.asura.webflux.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.support.exception.RoomNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 机房配置表。
 *
 * <p>三个机房各自代表一种情况，测试可以直接挑对应编号：</p>
 * <ul>
 *   <li>{@code nj-1}：正常，下游 30ms，温度低于阈值；</li>
 *   <li>{@code nj-2}：常态过热，基准温度就高于阈值；</li>
 *   <li>{@code sh-1}：下游 800ms，超过 200ms 的超时时间，必然走降级。</li>
 * </ul>
 */
@Service
public class RoomCatalog {

    private final Map<String, RoomProfile> rooms = Map.of(
            "nj-1", new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30),
            "nj-2", new RoomProfile("nj-2", "南阳二号机房", 26.0, 27.8, 30),
            "sh-1", new RoomProfile("sh-1", "上海一号机房", 27.0, 25.0, 800));

    public Optional<RoomProfile> find(String roomId) {
        return Optional.ofNullable(rooms.get(roomId));
    }

    public RoomProfile require(String roomId) {
        return find(roomId).orElseThrow(() -> new RoomNotFoundException(roomId));
    }

    public List<RoomProfile> all() {
        return rooms.values().stream().sorted((left, right) -> left.roomId().compareTo(right.roomId())).toList();
    }
}
