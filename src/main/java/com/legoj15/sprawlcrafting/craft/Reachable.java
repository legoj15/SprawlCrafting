package com.legoj15.sprawlcrafting.craft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import com.legoj15.solver.RecipeGraphSolver.RecipeInfo;

/**
 * Which items could come out of a stock at all, ignoring amounts. A recipe with a slot no such item fits can never
 * be crafted, so the solver, which spends up to 4096 attempts proving that per recipe, need not run.
 */
final class Reachable<K> {
    private final Index<K> index;
    private final Set<K> items;

    private Reachable(Index<K> index, Set<K> items) {
        this.index = index;
        this.items = items;
    }

    static <K> Index<K> index(Map<K, ? extends List<? extends RecipeInfo<?, K>>> producers) {
        return new Index<>(producers);
    }

    /** False means "ask the solver", also for recipes the index does not know. */
    boolean rulesOut(Object recipeId) {
        RecipeInfo<?, K> recipe = index.byId.get(recipeId);
        if (recipe == null) return false;
        for (List<K> slot : recipe.ingredientSlots()) {
            if (slot.stream().noneMatch(items::contains)) return true;
        }
        return false;
    }

    /** Depends on the recipes only, so one index serves every inventory change. */
    static final class Index<K> {
        private record Slot(int recipe, int slot) {}

        private final Map<Object, RecipeInfo<?, K>> byId = new HashMap<>();
        private final Map<K, List<Slot>> uses = new HashMap<>();
        private final List<K> results = new ArrayList<>();
        private final List<Integer> slotCounts = new ArrayList<>();

        private Index(Map<K, ? extends List<? extends RecipeInfo<?, K>>> producers) {
            for (List<? extends RecipeInfo<?, K>> recipes : producers.values()) {
                for (RecipeInfo<?, K> recipe : recipes) {
                    int number = results.size();
                    byId.put(recipe.id(), recipe);
                    results.add(recipe.result());
                    slotCounts.add(recipe.ingredientSlots().size());
                    for (int s = 0; s < recipe.ingredientSlots().size(); s++) {
                        for (K item : recipe.ingredientSlots().get(s)) {
                            uses.computeIfAbsent(item, k -> new ArrayList<>()).add(new Slot(number, s));
                        }
                    }
                }
            }
        }

        Reachable<K> from(Map<K, Long> stock, UnaryOperator<K> leftover) {
            Set<K> items = new HashSet<>();
            ArrayDeque<K> queue = new ArrayDeque<>();
            stock.forEach((item, count) -> {
                if (count > 0 && items.add(item)) queue.add(item);
            });
            int[] filled = new int[results.size()]; // bit per slot, a crafting grid has at most 9
            while (!queue.isEmpty()) {
                K item = queue.poll();
                K left = leftover.apply(item);
                if (left != null && items.add(left)) queue.add(left);
                for (Slot use : uses.getOrDefault(item, List.of())) {
                    int before = filled[use.recipe];
                    int after = before | 1 << use.slot;
                    filled[use.recipe] = after;
                    if (after != before && Integer.bitCount(after) == slotCounts.get(use.recipe)) {
                        K result = results.get(use.recipe);
                        if (items.add(result)) queue.add(result);
                    }
                }
            }
            return new Reachable<>(this, items);
        }
    }
}
