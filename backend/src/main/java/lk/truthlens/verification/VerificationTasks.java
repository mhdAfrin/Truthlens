package lk.truthlens.verification;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** Runs independent checks concurrently and returns results in the original order. */
final class VerificationTasks implements AutoCloseable {
    private final ExecutorService executor;

    VerificationTasks(int concurrency) {
        executor = Executors.newFixedThreadPool(concurrency);
    }

    <T, R> List<R> map(List<T> items, Function<T, R> check) {
        if (items.size() <= 1) return items.stream().map(check).toList();

        var tasks = items.stream()
            .map(item -> CompletableFuture.supplyAsync(() -> check.apply(item), executor))
            .toList();
        CompletableFuture.allOf(tasks.toArray(CompletableFuture<?>[]::new)).join();
        return tasks.stream().map(CompletableFuture::join).toList();
    }

    <T> void run(List<T> items, Consumer<T> check) {
        map(items, item -> {
            check.accept(item);
            return null;
        });
    }

    @Override
    public void close() {
        executor.shutdown();
    }
}
