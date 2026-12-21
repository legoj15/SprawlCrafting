package com.legoj15.sprawlcrafting.craft;

import com.legoj15.solver.RecipeGraphSolver;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

/** Prepared once per grid and recipe generation. R and K are opaque keys on the worker.
 * Only vanilla crafting slots (one item each, no station) belong in this adapter. */
final class RecipeBatch<R, K> {
    record Entry<R, K>(R id, List<List<K>> ingredientSlots, K result, int resultCount)
            implements RecipeGraphSolver.RecipeInfo<R, K> {}
    record Output<R>(Set<R> deferred, Set<R> protectedOnly, int candidates, int solves, int exhausted) {}
    private record Slot(int recipe, int index) {}

    private final List<Entry<R, K>> entries = new ArrayList<>();
    private final Map<K, List<Entry<R, K>>> producers = new HashMap<>();
    private final Map<K, List<Slot>> uses = new HashMap<>();
    private final Map<K, K> returns = new HashMap<>();
    private final int depth, attempts;

    RecipeBatch(Collection<? extends RecipeGraphSolver.RecipeInfo<R, K>> ordered,
                Function<K, K> remainder, int depth, int attempts) {
        this.depth = depth;
        this.attempts = attempts;
        int slots = 0;
        for (var source : ordered) {
            var entry = new Entry<>(source.id(), source.ingredientSlots().stream().map(List::copyOf).toList(),
                    source.result(), source.resultCount());
            producers.computeIfAbsent(entry.result(), k -> new ArrayList<>()).add(entry);
            for (var alternatives : entry.ingredientSlots()) {
                Slot slot = new Slot(entries.size(), slots++);
                for (K key : alternatives) {
                    uses.computeIfAbsent(key, k -> new ArrayList<>()).add(slot);
                }
            }
            entries.add(entry);
        }
        slotCount = slots;
        // Resolve mod hooks on the server thread, including null (no remainder).
        for (K key : uses.keySet()) returns.put(key, remainder.apply(key));
    }

    private final int slotCount;

    // Relax quantity, consumption and ordering. Every actual craft is reachable by induction
    // over its steps. A reachable ingredient may even release its container for free.
    private int[] remaining(Map<K, Long> stock) {
        int[] missing = new int[entries.size()];
        boolean[] filled = new boolean[slotCount];
        Set<K> seen = new HashSet<>();
        ArrayDeque<K> queue = new ArrayDeque<>();
        stock.forEach((key, count) -> { if (count > 0) queue.add(key); });
        for (int i = 0; i < missing.length; i++) {
            missing[i] = entries.get(i).ingredientSlots().size();
            if (missing[i] == 0) queue.add(entries.get(i).result());
        }
        while (!queue.isEmpty()) {
            K key = queue.remove();
            if (!seen.add(key)) continue;
            K container = returns.get(key);
            if (container != null) queue.add(container);
            for (Slot slot : uses.getOrDefault(key, List.of())) {
                if (filled[slot.index()]) continue;
                filled[slot.index()] = true;
                if (--missing[slot.recipe()] == 0) queue.add(entries.get(slot.recipe()).result());
            }
        }
        return missing;
    }

    Output<R> classify(Map<K, Long> plain, Map<K, Long> combined) {
        var solver = new RecipeGraphSolver<R, K>(k -> producers.getOrDefault(k, List.of()),
                returns::get, depth, attempts);
        int[] normal = remaining(plain);
        int[] extra = combined == null ? null : remaining(combined);
        Set<R> deferred = new HashSet<>(), protectedOnly = new HashSet<>();
        int candidates = 0, solves = 0, exhausted = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            var target = entries.get(i);
            if (normal[i] != 0 && (extra == null || extra[i] != 0)) continue;
            candidates++;
            if (normal[i] == 0) {
                solves++;
                var answer = solver.solveLong(target, plain);
                if (answer instanceof RecipeGraphSolver.Result.Success<R, K> success) {
                    if (success.steps().size() > 1) deferred.add(target.id());
                    continue;
                }
                if (((RecipeGraphSolver.Result.Failure<R, K>) answer).budgetExceeded()) exhausted++;
            }
            if (extra != null && extra[i] == 0) {
                solves++;
                var answer = solver.solveLong(target, combined);
                if (answer instanceof RecipeGraphSolver.Result.Success<R, K>) protectedOnly.add(target.id());
                else if (((RecipeGraphSolver.Result.Failure<R, K>) answer).budgetExceeded()) exhausted++;
            }
        }
        return new Output<>(deferred, protectedOnly, candidates, solves, exhausted);
    }
}
