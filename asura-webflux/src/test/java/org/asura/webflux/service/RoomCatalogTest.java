package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.exception.RoomNotFoundException;
import org.junit.jupiter.api.Test;

class RoomCatalogTest {

    private final RoomCatalog catalog = new RoomCatalog();

    @Test
    void findsKnownRoom() {
        assertThat(catalog.find("nj-1")).map(RoomProfile::name).contains("南阳一号机房");
    }

    @Test
    void returnsEmptyForUnknownRoom() {
        assertThat(catalog.find("xx-9")).isEmpty();
    }

    @Test
    void requireThrowsForUnknownRoom() {
        assertThatThrownBy(() -> catalog.require("xx-9"))
                .isInstanceOf(RoomNotFoundException.class)
                .hasMessageContaining("xx-9");
    }

    @Test
    void listsRoomsInStableOrder() {
        List<String> ids = catalog.all().stream().map(RoomProfile::roomId).toList();

        assertThat(ids).containsExactly("nj-1", "nj-2", "sh-1");
    }

    @Test
    void sortsRoomsEvenWhenIterationOrderIsReversed() {
        // 这条用例专门盯 all() 里的 comparator：把 compareTo 换成恒等比较（PIT 的
        // PrimitiveReturnsMutator 就是把比较结果返回 0），all() 会退化成"原样输出 Map 顺序"。
        // 默认表是 Map.of 建的，迭代顺序按 JVM 随机加盐，碰巧已经是升序时，上面那条 containsExactly
        // 就抓不到——run 里 asura-webflux 的 97.8%/98.3% 就是这么随机摆动的。
        // 这里手工喂一张倒序表：排序没做就一定输出 sh-1、nj-2、nj-1。
        Map<String, RoomProfile> reversed = new LinkedHashMap<>();
        reversed.put("sh-1", new RoomProfile("sh-1", "上海一号机房", 27.0, 25.0, 800));
        reversed.put("nj-2", new RoomProfile("nj-2", "南阳二号机房", 26.0, 27.8, 30));
        reversed.put("nj-1", new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30));

        List<String> ids = new RoomCatalog(reversed).all().stream().map(RoomProfile::roomId).toList();

        assertThat(ids).containsExactly("nj-1", "nj-2", "sh-1");
    }

    @Test
    void exactlyOneRoomIsConfiguredToBeSlow() {
        List<String> slow = catalog.all().stream()
                .filter(profile -> profile.slowDownstream(200))
                .map(RoomProfile::roomId)
                .toList();

        assertThat(slow).containsExactly("sh-1");
    }
}
