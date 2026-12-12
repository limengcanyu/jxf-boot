package org.asura.webflux.testsupport;

import java.util.ArrayList;
import java.util.List;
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
    private final List<T> values = new ArrayList<>();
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
