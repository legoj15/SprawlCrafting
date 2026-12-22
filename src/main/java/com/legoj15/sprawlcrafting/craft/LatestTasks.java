package com.legoj15.sprawlcrafting.craft;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.*;

/** Server-thread ownership. Workers only see detached callables. One queued job per player. */
final class LatestTasks<K, V> {
    private record Job<V>(long signature, FutureTask<V> task) {}
    private final Map<K, Job<V>> jobs = new HashMap<>();
    private ThreadPoolExecutor pool;

    void cancel(K key) {
        Job<V> old = jobs.remove(key);
        if (old != null) {
            old.task().cancel(true);
            pool.remove(old.task());
        }
    }

    boolean matches(K key, long signature) {
        Job<V> job = jobs.get(key);
        if (job == null) return false;
        if (job.signature() == signature) return true;
        cancel(key);
        return false;
    }

    void submit(K key, long signature, Callable<V> work) {
        cancel(key);
        if (pool == null) {
            pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
                Thread t = new Thread(r, "SprawlCrafting-classifier");
                t.setDaemon(true);
                return t;
            });
            pool.allowCoreThreadTimeOut(true);
        }
        FutureTask<V> task = new FutureTask<>(work);
        jobs.put(key, new Job<>(signature, task));
        pool.execute(task);
    }

    /** Never wait on a running solver. A failed request is removed so the next window retries. */
    V poll(K key, long signature) throws ExecutionException {
        if (!matches(key, signature)) return null;
        FutureTask<V> task = jobs.get(key).task();
        if (!task.isDone()) return null;
        jobs.remove(key);
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    void clear() {
        for (var job : jobs.values()) job.task().cancel(true);
        jobs.clear();
        if (pool != null) pool.shutdownNow();
        pool = null;
    }
}
