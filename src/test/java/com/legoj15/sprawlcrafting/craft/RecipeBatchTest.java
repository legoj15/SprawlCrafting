package com.legoj15.sprawlcrafting.craft;

import com.legoj15.solver.RecipeGraphSolver;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class RecipeBatchTest {
    @Test void exactParityAcrossCyclesChoicesQuantitiesAndRemainders() {
        var recipes = List.of(
                new RecipeBatch.Entry<>("boards", List.of(List.of("log", "bamboo")), "board", 4),
                new RecipeBatch.Entry<>("stick", List.of(List.of("board"), List.of("board")), "stick", 4),
                new RecipeBatch.Entry<>("tool", List.of(List.of("stick"), List.of("iron")), "tool", 1),
                new RecipeBatch.Entry<>("pack", List.of(List.of("iron"), List.of("iron")), "block", 1),
                new RecipeBatch.Entry<>("unpack", List.of(List.of("block")), "iron", 2),
                new RecipeBatch.Entry<>("drink", List.of(List.of("milk")), "food", 1),
                new RecipeBatch.Entry<>("meal", List.of(List.of("food"), List.of("bucket")), "meal", 1));
        var batch = new RecipeBatch<>(recipes, k -> k.equals("milk") ? "bucket" : null, 32, 4096);
        var solver = new RecipeGraphSolver<String,String>(
                k -> recipes.stream().filter(r -> r.result().equals(k)).toList(),
                k -> k.equals("milk") ? "bucket" : null, 32, 4096);
        assertEquals(0, batch.classify(Map.of(), null).solves());
        var keys = List.of("log","bamboo","board","stick","iron","block","milk","bucket");
        for (int mask = 0; mask < 256; mask++) {
            Map<String,Long> stock = new HashMap<>();
            for (int i = 0; i < keys.size(); i++) if ((mask & (1 << i)) != 0) stock.put(keys.get(i), 1L);
            var combined = new HashMap<>(stock);
            combined.put("iron", 4L);
            var result = batch.classify(stock, combined);
            for (var recipe : recipes) {
                var normal = solver.solveLong(recipe, stock);
                boolean directOrDeferred = normal instanceof RecipeGraphSolver.Result.Success<?,?>;
                assertEquals(normal instanceof RecipeGraphSolver.Result.Success<?,?> s && s.steps().size() > 1,
                        result.deferred().contains(recipe.id()));
                assertEquals(!directOrDeferred && solver.solveLong(recipe, combined)
                        instanceof RecipeGraphSolver.Result.Success<?,?>, result.protectedOnly().contains(recipe.id()));
            }
        }
    }

    @Test void replacementDisconnectFailureAndRestart() throws Exception {
        var tasks = new LatestTasks<String,Integer>();
        CountDownLatch entered = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        try {
            tasks.submit("p", 1, () -> {
                entered.countDown();
                try { new CountDownLatch(1).await(); } finally { interrupted.countDown(); }
                return 1;
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            assertNull(tasks.poll("p", 1));
            assertFalse(tasks.matches("p", 2));
            assertTrue(interrupted.await(3, TimeUnit.SECONDS));
            tasks.submit("p", 2, () -> 2);
            tasks.cancel("p");
            assertNull(tasks.poll("p", 2));
            tasks.submit("p", 3, () -> { throw new IllegalStateException(); });
            assertThrows(ExecutionException.class, () -> await(tasks, 3));
            assertFalse(tasks.matches("p", 3));
            tasks.clear();
            tasks.submit("p", 4, () -> 4);
            assertEquals(4, await(tasks, 4));
        } finally {
            tasks.clear();
        }
    }

    private int await(LatestTasks<String,Integer> tasks, long key) throws Exception {
        for (int i = 0; i < 3000; i++) {
            Integer result = tasks.poll("p", key);
            if (result != null) return result;
            Thread.sleep(1);
        }
        throw new TimeoutException();
    }
}
