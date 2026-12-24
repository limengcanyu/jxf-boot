package org.asura.cosid.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import me.ahoo.cosid.StringIdGenerator;
import me.ahoo.cosid.codec.IdCodec;
import me.ahoo.cosid.lease.Owner;
import me.ahoo.cosid.lease.SlotLease;
import me.ahoo.cosid.observe.GeneratorInfo;
import me.ahoo.cosid.runtime.CosIdRuntime;
import org.asura.cosid.controller.dto.BatchIdView;
import org.asura.cosid.controller.dto.IdView;
import org.junit.jupiter.api.Test;

/**
 * 纯单元测试：不启 Spring、不连库，{@code CosIdRuntime} 用 Mockito 假掉。
 *
 * <p>这里能测的是"服务层怎么用生成器"，测不到的是"生成器本身对不对"——那要靠 IT 上的真实
 * 库与真实 cosid。分界线画在有没有外部依赖上，不画在"重要不重要"上。
 */
class IdGeneratorServiceTest {

    /** 十进制 codec，方便断言 text 与 id 的对应关系；生产用的是 base62，见 application.yaml。 */
    private static final IdCodec DECIMAL = new IdCodec() {
        @Override
        public String encode(long id) {
            return Long.toString(id);
        }

        @Override
        public long decode(String text) {
            return Long.parseLong(text);
        }
    };

    @Test
    void batchRejectsCountOutOfRange() {
        IdGeneratorService service = new IdGeneratorService(mock(CosIdRuntime.class));

        assertThatThrownBy(() -> service.batch(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1 到 1000");
        assertThatThrownBy(() -> service.batch(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.batch(IdGeneratorService.MAX_BATCH + 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1001");
    }

    @Test
    void batchAcceptsBothBoundaries() {
        // 变异测试（PIT）在这里抓到两个存活变异：把 `count < 1` 改成 `count <= 1`、
        // 把 `count > MAX_BATCH` 改成 `count >= MAX_BATCH`，原来的测试全绿——因为它只测了
        // 越界的 0、-1、1001，从没测过"边界本身是合法的"。
        // 这类 off-by-one 在生产上的表现是"一次只取一个号就报错"或"取满 1000 个时莫名失败"，
        // 而常规覆盖率永远是 100%（分支被走过，只是走的是另一侧）。
        AtomicLong sequence = new AtomicLong(0);
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.stringGenerator(IdGeneratorService.DEFAULT))
                .thenReturn(new StringIdGenerator(sequence::incrementAndGet, DECIMAL));
        IdGeneratorService service = new IdGeneratorService(runtime);

        assertThat(service.batch(1).ids()).hasSize(1).containsExactly(1L);
        assertThat(service.batch(IdGeneratorService.MAX_BATCH).ids()).hasSize(IdGeneratorService.MAX_BATCH);
        // 1000 + 1 个号连续发出，说明第二边界没有多吃或少吃一个
        assertThatThrownBy(() -> service.batch(IdGeneratorService.MAX_BATCH + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void batchReturnsPairedIdsAndTexts() {
        AtomicLong sequence = new AtomicLong(41);
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.stringGenerator(IdGeneratorService.DEFAULT))
                .thenReturn(new StringIdGenerator(sequence::incrementAndGet, DECIMAL));

        BatchIdView view = new IdGeneratorService(runtime).batch(3);

        assertThat(view.ids()).containsExactly(42L, 43L, 44L);
        // text 与 id 必须指向同一个号：分成两次取号的话这里会变成 45/46/47
        assertThat(view.texts()).containsExactly("42", "43", "44");
    }

    @Test
    void nextAndNextOrderUseDifferentGenerators() {
        AtomicLong sequence = new AtomicLong(0);
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.stringGenerator(IdGeneratorService.DEFAULT))
                .thenReturn(new StringIdGenerator(sequence::incrementAndGet, DECIMAL));
        when(runtime.stringGenerator(IdGeneratorService.ORDER))
                .thenReturn(new StringIdGenerator(sequence::incrementAndGet, DECIMAL));
        IdGeneratorService service = new IdGeneratorService(runtime);

        IdView def = service.next();
        IdView order = service.nextOrder();

        assertThat(def.id()).isEqualTo(1L);
        assertThat(order.id()).isEqualTo(2L);
        verify(runtime).stringGenerator(IdGeneratorService.DEFAULT);
        verify(runtime).stringGenerator(IdGeneratorService.ORDER);
    }

    /**
     * 槽位视图是"库里那行租约"的直译，这里钉住字段映射与剩余秒数的算法。
     *
     * <p>剩余秒数用 {@code expiresAt - storeNow} 而不是 {@code - now}：storeNow 是**存储侧的当前时间**，
     * 应用机器的时钟比库快 5 分钟时，用本地 now 会算出"还剩 5 分钟"，其实槽已经过期了。
     */
    @Test
    void slotViewMirrorsLeaseFields() {
        SlotLease lease = SlotLease.builder()
                .namespace("asura-cosid")
                .slot(3)
                .owner(new Owner("host:pid", UUID.randomUUID()))
                .fence(7)
                .expiresAt(1_000)
                .floor(0)
                .ceiling(4_194_303)
                .storeNow(400)
                .build();
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.slot()).thenReturn(Optional.of(lease));

        var view = new IdGeneratorService(runtime).slot().orElseThrow();

        assertThat(view.namespace()).isEqualTo("asura-cosid");
        assertThat(view.slot()).isEqualTo(3);
        assertThat(view.fence()).isEqualTo(7);
        assertThat(view.remainingSeconds()).isEqualTo(600);
        assertThat(view.floor()).isZero();
        assertThat(view.ceiling()).isEqualTo(4_194_303);
    }

    /** 租约已经过期（storeNow 超过 expiresAt）时剩余秒数钳到 0，不能出现负数。 */
    @Test
    void slotViewClampsExpiredLeaseToZero() {
        SlotLease lease = SlotLease.builder()
                .namespace("asura-cosid").slot(0).owner(new Owner("k", UUID.randomUUID()))
                .expiresAt(100).floor(0).ceiling(10).storeNow(150).build();
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.slot()).thenReturn(Optional.of(lease));

        assertThat(new IdGeneratorService(runtime).slot().orElseThrow().remainingSeconds()).isZero();
    }

    /** strategies 直接透传 describe()：名字、策略、存储、细节都不改写。 */
    @Test
    void strategiesPassThroughDescribe() {
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.describe()).thenReturn(Map.of(
                IdGeneratorService.DEFAULT,
                GeneratorInfo.builder(IdGeneratorService.DEFAULT, "snowflake").store("db")
                        .detail("epoch", "2024-01-01T00:00:00Z").build()));

        var list = new IdGeneratorService(runtime).strategies();

        assertThat(list).hasSize(1);
        assertThat(list.get(0).name()).isEqualTo("default");
        assertThat(list.get(0).strategy()).isEqualTo("snowflake");
        assertThat(list.get(0).store()).isEqualTo("db");
        assertThat(list.get(0).details()).containsEntry("epoch", "2024-01-01T00:00:00Z");
    }

    @Test
    void slotIsEmptyWhenLeaseIsNotEnabled() {
        CosIdRuntime runtime = mock(CosIdRuntime.class);
        when(runtime.slot()).thenReturn(java.util.Optional.empty());

        assertThat(new IdGeneratorService(runtime).slot()).isEmpty();
    }
}