package com.lumina.ae2_gvt.twinstar_machine.blockentity;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.lumina.ae2_gvt.config.Config;
import com.lumina.ae2_gvt.recipes.RecipeAmounts;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity.State;
import com.lumina.ae2_gvt.twinstar_machine.recipe.BatchMath;
import com.lumina.ae2_gvt.twinstar_machine.recipe.PolarRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

/** The queue tracks work, not ownership of ingredients. Only a completed batch consumes material. */
final class PolarProcessor {
    private final PolarControllerBlockEntity owner;
    private final Map<ResourceLocation, Long> orders = new LinkedHashMap<>();
    private final Map<ResourceLocation, PolarRecipe> recipes = new LinkedHashMap<>();
    // Only needed if ME accepted less than simulated (e.g. two results compete for the last cell byte).
    private final Map<AEKey, Long> undelivered = new LinkedHashMap<>();
    private RecipeManager manager;
    private ResourceLocation current;
    private boolean ordered;
    private long energy;
    private int runs, progress, duration;
    private boolean paused;
    private boolean dirty = true;
    private State waiting = State.IDLE;

    PolarProcessor(PolarControllerBlockEntity owner) {
        this.owner = owner;
    }

    void inputsChanged() { dirty = true; }
    int progress() { return progress; }
    int duration() { return Math.max(1, duration); }
    int runs() { return runs; }
    int orderCount() { return orders.size(); }
    boolean paused() { return paused; }

    private void refresh(ServerLevel level) {
        if (manager == level.getRecipeManager()) return;
        manager = level.getRecipeManager();
        recipes.clear();
        for (RecipeHolder<PolarRecipe> holder : manager.getAllRecipesFor(TwinStarMachine.RECIPE.get()))
            recipes.put(holder.id(), holder.value());
        boolean changed = orders.keySet().removeIf(id -> !recipes.containsKey(id));
        if (current != null) {
            var recipe = recipes.get(current);
            if (recipe == null || recipe.time() != duration || !RecipeAmounts.fits(recipe.energy(), runs)
                    || recipe.energy() * runs != energy || progress < 0 || progress >= duration
                    || (ordered && orders.getOrDefault(current, 0L) < runs)) {
                clearBatch();
                changed = true;
            }
        }
        dirty = true;
        if (changed) owner.saveChanges();
    }

    boolean push(ServerLevel level, IPatternDetails pattern, KeyCounter[] supplied) {
        if (paused || !owner.formed()) return false;
        refresh(level);
        try {
            Map<AEKey, Long> pushed = new LinkedHashMap<>();
            for (var counter : supplied) {
                for (var stack : counter) {
                    if (stack.getLongValue() < 0) return false;
                    if (stack.getLongValue() > 0) pushed.merge(stack.getKey(), stack.getLongValue(), Math::addExact);
                }
            }
            if (pushed.isEmpty() || pushed.size() > owner.getInputs().size()) return false;
            var plan = new SlotPlan(owner.getInputs());
            for (var stack : pushed.entrySet())
                if (plan.add(stack.getKey(), stack.getValue()) != 0) return false;
            var in = new PolarRecipe.Input(pushed.keySet().toArray(AEKey[]::new),
                    pushed.values().stream().mapToLong(Long::longValue).toArray());
            var wanted = PolarRecipe.totals(pattern.getOutputs());
            for (var candidate : recipes.entrySet()) {
                long count = candidate.getValue().ordered(in, wanted);
                if (count == 0) continue;
                orders.merge(candidate.getKey(), count, Math::addExact);
                plan.apply();
                dirty = true;
                owner.saveChanges();
                return true;
            }
        } catch (ArithmeticException invalidAmount) {
            return false;
        }
        return false;
    }

    void pauseAndClear() {
        paused = true;
        orders.clear();
        clearBatch();
        owner.saveChanges();
    }

    void resume() {
        paused = false;
        dirty = true;
        owner.saveChanges();
    }

    private void clearBatch() {
        current = null;
        ordered = false;
        runs = progress = duration = 0;
        energy = 0;
        dirty = true;
    }

    State tick(ServerLevel level, PolarBuffer buffer, int speed) {
        refresh(level);
        if (!undelivered.isEmpty()) flushResults();
        if (paused) return State.PAUSED;
        if (!undelivered.isEmpty()) return State.BLOCKED;
        if (current == null) {
            if (!dirty && (level.getGameTime() + owner.getBlockPos().asLong()) % 5 != 0) return waiting;
            dirty = false;
            waiting = State.IDLE;
            buffer.rate = 0;
            if (recipes.isEmpty() || (orders.isEmpty() && owner.getInputs().isEmpty())) return waiting;
            var in = PolarRecipe.Input.of(owner.getInputs());
            for (var id : orders.isEmpty() ? recipes.keySet() : orders.keySet()) {
                if (start(id, in, buffer, speed)) break;
                // Free processing follows recipe order even if the first match is waiting on FE or space.
                if (orders.isEmpty() && waiting != State.IDLE) break;
            }
            if (current == null) return waiting;
        }
        var recipe = recipes.get(current);
        boolean finish = speed >= duration - progress;
        long[] taken = null;
        if (dirty || finish) {
            taken = recipe.match(PolarRecipe.Input.of(owner.getInputs())).take(runs);
            if (taken == null) {
                buffer.rate = 0;
                return State.MISSING;
            }
            dirty = false;
        }
        if (finish && !fits(PolarRecipe.totals(recipe.results()), runs)) {
            buffer.rate = 0;
            return State.BLOCKED;
        }
        long cost = BatchMath.cost(energy, duration, progress, speed);
        buffer.rate = cost;
        if (!buffer.pay(cost)) return State.NO_POWER;
        owner.saveChanges();
        if (!finish) {
            progress += speed;
            return State.RUNNING;
        }
        var slots = owner.getInputs();
        for (int i = 0; i < taken.length; i++)
            if (taken[i] > 0) slots.extract(i, slots.getKey(i), taken[i], Actionable.MODULATE);
        if (ordered) orders.compute(current, (id, count) -> count == runs ? null : count - runs);
        for (var product : PolarRecipe.totals(recipe.results()).entrySet())
            undelivered.put(product.getKey(), product.getValue() * runs);
        clearBatch();
        flushResults();
        return undelivered.isEmpty() ? State.RUNNING : State.BLOCKED;
    }

    private boolean start(ResourceLocation id, PolarRecipe.Input in, PolarBuffer buffer, int speed) {
        var recipe = recipes.get(id);
        var match = recipe.match(in);
        int bound = (int) Math.min(Config.POLAR_PARALLEL.get(), orders.getOrDefault(id, Long.MAX_VALUE));
        bound = (int) Math.min(bound, Long.MAX_VALUE / recipe.energy());
        if (match.take(1) == null) {
            if (!orders.isEmpty() && waiting == State.IDLE) waiting = State.MISSING;
            return false;
        }
        int count = BatchMath.maximum(bound, n -> match.take(n) != null);
        var products = PolarRecipe.totals(recipe.results());
        count = BatchMath.maximum(count, n -> fits(products, n));
        if (count == 0) {
            waiting = State.BLOCKED;
            return false;
        }
        long target = BatchMath.cost(recipe.energy() * count, recipe.time(), 0, speed);
        buffer.rate = Math.max(buffer.rate, target);
        count = BatchMath.maximum(count, n -> buffer.canPay(BatchMath.cost(recipe.energy() * n, recipe.time(), 0, speed)));
        if (count == 0) {
            waiting = State.NO_POWER;
            return false;
        }
        current = id;
        ordered = !orders.isEmpty();
        runs = count;
        duration = recipe.time();
        energy = recipe.energy() * runs;
        return true;
    }

    private boolean fits(Map<AEKey, Long> products, int count) {
        var plan = new SlotPlan(owner.getOutputs());
        for (var stack : products.entrySet()) {
            if (!RecipeAmounts.fits(stack.getValue(), count)) return false;
            long amount = stack.getValue() * count;
            long sent = owner.offer(stack.getKey(), amount, Actionable.SIMULATE);
            if (plan.add(stack.getKey(), amount - sent) > 0) return false;
        }
        return true;
    }

    private void flushResults() {
        var plan = new SlotPlan(owner.getOutputs());
        var iterator = undelivered.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var key = entry.getKey();
            long amount = entry.getValue();
            long left = plan.add(key, amount - owner.offer(key, amount, Actionable.MODULATE));
            if (left != amount) owner.saveChanges();
            if (left == 0) iterator.remove();
            else entry.setValue(left);
        }
        plan.apply();
    }

    void recover(Map<AEKey, BigInteger> recovery) {
        undelivered.forEach((key, amount) -> recovery.merge(key, BigInteger.valueOf(amount), BigInteger::add));
        undelivered.clear();
    }

    void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("paused", paused);
        if (current != null) {
            tag.putString("current", current.toString());
            tag.putBoolean("ordered", ordered);
            tag.putInt("runs", runs);
            tag.putInt("duration", duration);
            tag.putLong("cost", energy);
            tag.putInt("progress", progress);
        }
        var queue = new ListTag();
        orders.forEach((id, count) -> {
            var entry = new CompoundTag();
            entry.putString("id", id.toString());
            entry.putLong("count", count);
            queue.add(entry);
        });
        tag.put("orders", queue);
        var pending = new ListTag();
        undelivered.forEach((key, count) -> pending.add(GenericStack.writeTag(registries, new GenericStack(key, count))));
        tag.put("pending", pending);
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        manager = null;
        paused = tag.getBoolean("paused");
        clearBatch();
        if (tag.contains("current")) {
            current = ResourceLocation.tryParse(tag.getString("current"));
            ordered = tag.getBoolean("ordered");
            runs = tag.getInt("runs");
            duration = tag.getInt("duration");
            energy = tag.getLong("cost");
            progress = tag.getInt("progress");
        }
        orders.clear();
        for (Tag item : tag.getList("orders", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            var id = ResourceLocation.tryParse(entry.getString("id"));
            if (id != null && entry.getLong("count") > 0) orders.put(id, entry.getLong("count"));
        }
        undelivered.clear();
        for (Tag item : tag.getList("pending", Tag.TAG_COMPOUND)) {
            var stack = GenericStack.readTag(registries, (CompoundTag) item);
            if (stack != null && stack.amount() > 0) undelivered.put(stack.what(), stack.amount());
        }
    }
}
