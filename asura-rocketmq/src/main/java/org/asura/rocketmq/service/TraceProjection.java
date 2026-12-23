package org.asura.rocketmq.service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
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
        // compute 里只能返回"新的映射值"，判定结果得带出来。用一个枚举而不是三个布尔：
        // 三面标志位写出来必然有"三者皆假"的组合，那条分支永远走不到，覆盖率上是个假洞，
        // 读代码的人也会问"三个都假时算什么"。
        AtomicReference<Outcome> outcome = new AtomicReference<>(Outcome.DUPLICATE);
        timelines.compute(trace.waybillNo(), (waybillNo, current) -> {
            if (current == null) {
                outcome.set(Outcome.ACCEPTED);
                return ParcelTimeline.startingWith(trace);
            }
            // 序号相等是重投造成的重复，序号更小才是真的乱序（生产端或队列映射出了错）。
            // 两者都忽略，但分开计数：重复是正常的，乱序是需要查的。
            if (current.lastSequence() == trace.sequence()) {
                outcome.set(Outcome.DUPLICATE);
                return current;
            }
            if (current.lastSequence() > trace.sequence()) {
                outcome.set(Outcome.OUT_OF_ORDER);
                return current;
            }
            // 序号是新的，但时间线已经签收：再往后的轨迹一律不收。
            // 不拦的话「已签收」会被后来的 IN_TRANSIT 覆盖回去，latestStatus 从 DELIVERED 倒退，
            // 面单状态跟着错，而 {@code ParcelTrace#isTerminal()} 就成了一句没人执行的约定。
            if (current.latestStatus().isTerminal()) {
                outcome.set(Outcome.AFTER_TERMINAL);
                return current;
            }
            outcome.set(Outcome.ACCEPTED);
            return current.append(trace);
        });
        // 四类结果互斥，各自只记自己那一类。原来是"先给重复 +1，再按情况追加"：
        // 一次乱序会让"重复"和"乱序"同时 +1，一次终态拒绝会让"重复"和"终态拒绝"同时 +1。
        // 于是 /api/stats 上的"重复"既可能是上游重投、也可能是队列映射错了、还可能是签收后状态机倒退，
        // 三种故障压成一个数，读数的人只能猜。
        // 写成 if 链而不是 switch：枚举 switch 的编译器产物里有一个"没有匹配的枚举常量"的合成分支，
        // 永远走不到，JaCoCo 会一直留一个缺口。四条分支各自可达，覆盖率才代表真实行为。
        if (outcome.get() == Outcome.ACCEPTED) {
            accepted.incrementAndGet();
            return true;
        }
        if (outcome.get() == Outcome.DUPLICATE) {
            skippedDuplicates.incrementAndGet();
        } else if (outcome.get() == Outcome.OUT_OF_ORDER) {
            skippedOutOfOrder.incrementAndGet();
        } else {
            rejectedAfterTerminal.incrementAndGet();
        }
        return false;
    }

    /** {@link #apply} 的四类结果，互斥且顺序固定（见 README「判重」一节）。 */
    private enum Outcome {
        ACCEPTED,
        DUPLICATE,
        OUT_OF_ORDER,
        AFTER_TERMINAL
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

    /** 序号与已有相同的条数（重投）。不含乱序与终态拒绝——那两类各有自己的计数。 */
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
