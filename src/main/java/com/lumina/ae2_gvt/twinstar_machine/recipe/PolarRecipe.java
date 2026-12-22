package com.lumina.ae2_gvt.twinstar_machine.recipe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.util.ConfigInventory;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

/** Energy is the total FE for one operation. The two stars are structure members, never recipe slots. */
public record PolarRecipe(List<SizedIngredient> ingredients, List<GenericStack> keys, List<GenericStack> results,
                          long energy, int time) implements Recipe<PolarRecipe.Input> {
    public record Input(AEKey[] types, long[] amounts) implements RecipeInput {
        public static Input of(ConfigInventory inventory) {
            Input in = new Input(new AEKey[inventory.size()], new long[inventory.size()]);
            for (int i = 0; i < in.size(); i++) {
                in.types[i] = inventory.getKey(i);
                in.amounts[i] = inventory.getAmount(i);
            }
            return in;
        }

        @Override public int size() { return types.length; }
        @Override public ItemStack getItem(int i) {
            return types[i] instanceof AEItemKey item ? item.toStack() : ItemStack.EMPTY;
        }
    }

    /** Evaluate item predicates once, then reuse the match table while searching for a batch size. */
    public record Match(long[] available, long[] required, boolean[][] accepts) {
        public long[] take(long runs) { return BatchMath.allocate(available, required, accepts, runs); }
    }

    public Match match(Input in) {
        long[] required = new long[ingredients.size() + keys.size()];
        boolean[][] accepts = new boolean[required.length][in.size()];
        int row = 0;
        for (GenericStack key : keys) {
            required[row] = key.amount();
            for (int i = 0; i < in.size(); i++) accepts[row][i] = key.what().equals(in.types[i]);
            row++;
        }
        for (SizedIngredient cost : ingredients) {
            required[row] = cost.count();
            for (int i = 0; i < in.size(); i++)
                accepts[row][i] = in.types[i] instanceof AEItemKey && cost.ingredient().test(in.getItem(i));
            row++;
        }
        return new Match(in.amounts, required, accepts);
    }

    public static Map<AEKey, Long> totals(List<GenericStack> stacks) {
        Map<AEKey, Long> totals = new LinkedHashMap<>();
        for (var s : stacks) {
            if (s.amount() <= 0) throw new ArithmeticException("Non-positive amount");
            totals.merge(s.what(), s.amount(), Math::addExact);
        }
        return totals;
    }

    /** A provider may omit by-products. All stated outputs and the complete push must agree on one multiplier. */
    public long ordered(Input in, Map<AEKey, Long> wanted) {
        var products = totals(results);
        long runs = 0;
        for (var entry : wanted.entrySet()) {
            long unit = products.getOrDefault(entry.getKey(), 0L);
            if (unit <= 0 || entry.getValue() % unit != 0) return 0;
            long count = entry.getValue() / unit;
            if (runs != 0 && count != runs) return 0;
            runs = count;
        }
        return runs > 0 && java.util.Arrays.equals(match(in).take(runs), in.amounts) ? runs : 0;
    }

    @Override public boolean matches(Input in, Level level) { return match(in).take(1) != null; }
    @Override public boolean canCraftInDimensions(int width, int height) { return true; }
    @Override public boolean isSpecial() { return true; }
    @Override public RecipeSerializer<?> getSerializer() { return TwinStarMachine.SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return TwinStarMachine.RECIPE.get(); }
    @Override public ItemStack assemble(Input in, HolderLookup.Provider registries) { return getResultItem(registries); }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) {
        var first = results.getFirst();
        return first.what() instanceof AEItemKey item ? item.toStack((int) Math.min(Integer.MAX_VALUE, first.amount()))
                : GenericStack.wrapInItemStack(first);
    }
    @Override public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> list = NonNullList.create();
        ingredients.forEach(i -> list.add(i.ingredient()));
        return list;
    }

    public static final class Serializer implements RecipeSerializer<PolarRecipe> {
        private static final MapCodec<PolarRecipe> CODEC = RecordCodecBuilder.<PolarRecipe>mapCodec(i -> i.group(
                SizedIngredient.FLAT_CODEC.listOf().optionalFieldOf("ingredients", List.of()).forGetter(PolarRecipe::ingredients),
                GenericStack.CODEC.listOf().optionalFieldOf("keys", List.of()).forGetter(PolarRecipe::keys),
                GenericStack.CODEC.listOf().fieldOf("results").forGetter(PolarRecipe::results),
                Codec.LONG.fieldOf("energy").forGetter(PolarRecipe::energy),
                Codec.intRange(1, Integer.MAX_VALUE).fieldOf("time").forGetter(PolarRecipe::time)
        ).apply(i, PolarRecipe::new)).validate(r -> {
            if (r.energy <= 0) return DataResult.error(() -> "Energy must be positive");
            int count = r.ingredients.size() + r.keys.size();
            if (count < 1 || count > 12 || r.results.isEmpty() || r.results.size() > 12)
                return DataResult.error(() -> "Expected 1..12 inputs and 1..12 results");
            try {
                totals(r.keys);
                totals(r.results);
            } catch (ArithmeticException ex) {
                return DataResult.error(() -> "AEKey amounts and their sums must be positive signed longs");
            }
            return DataResult.success(r);
        });
        private static final StreamCodec<RegistryFriendlyByteBuf, PolarRecipe> STREAM = StreamCodec.composite(
                SizedIngredient.STREAM_CODEC.apply(ByteBufCodecs.list()), PolarRecipe::ingredients,
                GenericStack.STREAM_CODEC.apply(ByteBufCodecs.list()), PolarRecipe::keys,
                GenericStack.STREAM_CODEC.apply(ByteBufCodecs.list()), PolarRecipe::results,
                ByteBufCodecs.VAR_LONG, PolarRecipe::energy, ByteBufCodecs.VAR_INT, PolarRecipe::time, PolarRecipe::new);
        @Override public MapCodec<PolarRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, PolarRecipe> streamCodec() { return STREAM; }
    }
}
