package org.asura.rocketmq.service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.asura.rocketmq.domain.ParcelTimeline;
import org.asura.rocketmq.domain.ParcelTrace;
import org.springframework.stereotype.Service;

/**
 * 运单时间线投影：判重 + 追加。
 *
 * <p>判重放在 {@link ConcurrentMap#compute} 里而不是「先查再写」：顺序消费虽然单线程处理，
 * 但重投是常态（网络抖动、broker 主动重发），查与写之间有窗口就会出现同一条轨迹进两次。
 * 判重依据是 {@code sequence} 而不是 msgId：同一条轨迹被业务方重复提交时 msgId 不同，
 * 只有序号能识别出「这条我已经有了」。</p>
 *
 * <p>这里的内存实现是为了让示例可跑；生产上换成「按 waybillNo 分片的数据库表 + 唯一索引
 * (waybill_no, sequence)」，语义完全一致。</p>
 */
@Service
public class TraceProjection {

    private final ConcurrentMap<String, ParcelTimeline> timelines = new ConcurrentHashMap<>();
    private final AtomicInteger accepted = new AtomicInteger();
    private final AtomicInteger skippedDuplicates = new AtomicInteger();
    private final AtomicInteger skippedOutOfOrder = new AtomicInteger();
    private final AtomicInteger rejectedAfterTerminal = new AtomicInteger();

    /**
     * 接受一条轨迹。
     *
     * @return {@code true} 表示已追加；{@code false} 表示序号不比已有的新，已忽略
     */
    public boolean apply(ParcelTrace trace) {
        AtomicBoolean acceptedNow = new AtomicBoolean(false);
        AtomicBoolean outOfOrder = new AtomicBoolean(false);
        AtomicBoolean afterTerminal = new AtomicBoolean(false);
        timelines.compute(trace.waybillNo(), (waybillNo, current) -> {
            if (current == null) {
                acceptedNow.set(true);
                return ParcelTimeline.startingWith(trace);
            }
            // 序号相等是重投造成的重复，序号更小才是真的乱序（生产端或队列映射出了错）。
            // 两者都忽略，但分开计数：重复是正常的，乱序是需要查的。
            if (current.lastSequence() == trace.sequence()) {
                return current;
            }
            if (current.lastSequence() > trace.sequence()) {
                outOfOrder.set(true);
                return current;
            }
            // 序号是新的，但时间线已经签收：再往后的轨迹一律不收。
            // 不拦的话「已签收」会被后来的 IN_TRANSIT 覆盖回去，latestStatus 从 DELIVERED 倒退，
            // 面单状态跟着错，而 {@code ParcelTrace#isTerminal()} 就成了一句没人执行的约定。
            if (current.latestStatus().isTerminal()) {
                afterTerminal.set(true);
                return current;
            }
            acceptedNow.set(true);
            return current.append(trace);
        });
        if (acceptedNow.get()) {
            accepted.incrementAndGet();
            return true;
        }
        skippedDuplicates.incrementAndGet();
        if (outOfOrder.get()) {
            skippedOutOfOrder.incrementAndGet();
        }
        if (afterTerminal.get()) {
            rejectedAfterTerminal.incrementAndGet();
        }
        return false;
    }

    public Optional<ParcelTimeline> find(String waybillNo) {
        return Optional.ofNullable(timelines.get(waybillNo));
    }

    public List<ParcelTimeline> all() {
        return timelines.values().stream()
                .sorted((left, right) -> left.waybillNo().compareTo(right.waybillNo()))
                .toList();
    }

    public int acceptedCount() {
        return accepted.get();
    }

    public int skippedDuplicateCount() {
        return skippedDuplicates.get();
    }

    public int skippedOutOfOrderCount() {
        return skippedOutOfOrder.get();
    }

    /** 签收之后仍上报的轨迹条数。不为 0 说明上游状态机有问题，需要查。 */
    public int rejectedAfterTerminalCount() {
        return rejectedAfterTerminal.get();
    }

    public void clear() {
        timelines.clear();
        accepted.set(0);
        skippedDuplicates.set(0);
        skippedOutOfOrder.set(0);
        rejectedAfterTerminal.set(0);
    }
}
