package com.elasticpanel.ui.support;

import javafx.application.Platform;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 只保留最新一次异步任务的结果。
 *
 * <p>任务在注入的虚拟线程执行器中运行，完成回调自动切回 JavaFX 线程；
 * 如果期间发起了更新的任务或调用了 {@link #cancel()}，旧结果会被丢弃。</p>
 */
public final class LatestTask {

    private final ExecutorService executor;
    private final AtomicLong generation = new AtomicLong();

    public LatestTask(ExecutorService executor) {
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    public <T> void run(Supplier<T> supplier, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        Objects.requireNonNull(supplier, "supplier");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onError, "onError");
        long token = generation.incrementAndGet();
        CompletableFuture.supplyAsync(supplier, executor)
                .whenComplete((result, error) -> Platform.runLater(() -> {
                    if (generation.get() != token) {
                        return;
                    }
                    if (error != null) {
                        onError.accept(unwrap(error));
                    } else {
                        onSuccess.accept(result);
                    }
                }));
    }

    /**
     * 作废当前在途任务，之后完成的旧结果不会再触发回调。
     */
    public void cancel() {
        generation.incrementAndGet();
    }

    public static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
