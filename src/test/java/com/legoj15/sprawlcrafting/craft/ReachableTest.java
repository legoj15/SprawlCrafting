package com.legoj15.sprawlcrafting.craft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.legoj15.solver.RecipeGraphSolver;
import com.legoj15.solver.RecipeGraphSolver.RecipeInfo;
import com.legoj15.solver.RecipeGraphSolver.Result;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Random recipe graphs, cycles and leftover containers included. */
class ReachableTest {
    record Recipe(String id, List<List<String>> ingredientSlots, String result, int resultCount) implements RecipeInfo<String, String> {}

    @Test
    void neverRulesOutWhatTheSolverCanMake() {
        int makeable = 0, rejected = 0;
        for (int seed = 0; seed < 400; seed++) {
            Random random = new Random(seed);
            int items = 5 + random.nextInt(25);
            Map<String, List<Recipe>> producers = new HashMap<>();
            List<Recipe> all = new ArrayList<>();
            for (int i = 0; i < items * 2; i++) {
                List<List<String>> slots = new ArrayList<>();
                for (int s = 1 + random.nextInt(4); s > 0; s--) {
                    Set<String> options = new LinkedHashSet<>();
                    for (int o = 1 + random.nextInt(3); o > 0; o--) options.add("i" + random.nextInt(items));
                    slots.add(List.copyOf(options));
                }
                Recipe recipe = new Recipe("r" + i, slots, "i" + random.nextInt(items), 1 + random.nextInt(4));
                all.add(recipe);
                producers.computeIfAbsent(recipe.result(), k -> new ArrayList<>()).add(recipe);
            }
            Map<String, String> leftovers = Map.of("i0", "i1", "i2", "i3");
            Map<String, Long> stock = new HashMap<>();
            for (int i = random.nextInt(6); i > 0; i--) stock.put("i" + random.nextInt(items), (long) random.nextInt(12));

            var solver = new RecipeGraphSolver<String, String>(i -> producers.getOrDefault(i, List.of()), leftovers::get, 32, 128);
            var reachable = Reachable.index(producers).from(stock, leftovers::get);
            for (Recipe recipe : all) {
                boolean solved = solver.solveLong(recipe, stock) instanceof Result.Success;
                boolean impossible = reachable.rulesOut(recipe.id());
                assertFalse(solved && impossible, () -> "rejected makeable " + recipe);
                if (solved) makeable++;
                if (impossible) rejected++;
            }
            assertFalse(reachable.rulesOut("not a recipe"), "unknown recipes must go to the solver");
        }
        assertTrue(makeable > 1000 && rejected > 1000, "test is too weak: " + makeable + "/" + rejected);
    }
}
