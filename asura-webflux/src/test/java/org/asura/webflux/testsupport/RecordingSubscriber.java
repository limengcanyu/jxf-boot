package org.asura.webflux.testsupport;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;

/**
 * 手动控制请求量的订阅者。
 *
 * <p>{@code AssertSubscriber} 在 reactor-test 3.8 之后已经没有这个类了，
 * 而 {@link BaseSubscriber} 的 {@code request(long)} 是 protected，外部调不到，
 * 所以包一层把"什么时候要、要几条"暴露出来——这正是测背压丢弃必须的能力。</p>
 */
public final class RecordingSubscriber<T> extends BaseSubscriber<T> {

    private final long initialRequest;
    /**
     * 用 {@link CopyOnWriteArrayList} 而不是 {@code ArrayList}：生产循环跑在 parallel 调度线程上，
     * 断言跑在测试线程上，普通 ArrayList 会在"测试正在遍历、生产者正在 add"时抛
     * {@code ConcurrentModificationException}——这个异常只跟线程时序有关，本机不复现、CI 上偶发。
     */
    private final List<T> values = new CopyOnWriteArrayList<>();
    private boolean completed;
    private Throwable error;

    public RecordingSubscriber(long initialRequest) {
        this.initialRequest = initialRequest;
    }

    public RecordingSubscriber() {
        this(0);
    }

    @Override
    protected void hookOnSubscribe(Subscription subscription) {
        if (initialRequest > 0) {
            request(initialRequest);
        }
    }

    @Override
    protected void hookOnNext(T value) {
        values.add(value);
    }

    @Override
    protected void hookOnComplete() {
        completed = true;
    }

    @Override
    protected void hookOnError(Throwable throwable) {
        error = throwable;
    }

    public void requestMore(long n) {
        request(n);
    }

    public List<T> values() {
        return values;
    }

    public boolean completed() {
        return completed;
    }

    public Throwable error() {
        return error;
    }
}
