package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.support.exception.RoomNotFoundException;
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
    void exactlyOneRoomIsConfiguredToBeSlow() {
        List<String> slow = catalog.all().stream()
                .filter(profile -> profile.slowDownstream(200))
                .map(RoomProfile::roomId)
                .toList();

        assertThat(slow).containsExactly("sh-1");
    }
}
