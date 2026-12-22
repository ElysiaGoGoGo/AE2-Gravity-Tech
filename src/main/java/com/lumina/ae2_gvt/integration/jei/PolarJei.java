package com.lumina.ae2_gvt.integration.jei;

import java.util.Arrays;
import java.util.List;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.lumina.ae2_gvt.graviton.GravitonKey;
import com.lumina.ae2_gvt.graviton.Gravitons;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.recipe.PolarRecipe;
import com.lumina.lmb.compat.CountedItemRenderer;
import com.lumina.lmb.compat.RecipeNumbers;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.neoforge.NeoForgeTypes;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

@JeiPlugin
public class PolarJei implements IModPlugin {
    public static final RecipeType<RecipeHolder<PolarRecipe>> TYPE =
            RecipeType.createRecipeHolderType(TwinStarMachine.ID);

    @Override
    public ResourceLocation getPluginUid() {
        return TwinStarMachine.ID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new Category(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        var level = Minecraft.getInstance().level;
        if (level != null)
            registration.addRecipes(TYPE, level.getRecipeManager().getAllRecipesFor(TwinStarMachine.RECIPE.get()));
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(TwinStarMachine.CONTROLLER.get(), TYPE);
    }

    private static final class Category implements IRecipeCategory<RecipeHolder<PolarRecipe>> {
        private static final int SLOT = 18, COLUMNS = 3, ROWS = 4, ARROW_X = COLUMNS * SLOT + 6, OUT_X = ARROW_X + 30;
        private static final int WIDTH = OUT_X + 3 * SLOT, HEIGHT = ROWS * SLOT + 12;
        private final IDrawable icon;
        private final IDrawableStatic arrow;

        Category(IGuiHelper gui) {
            this.icon = gui.createDrawableItemLike(TwinStarMachine.CONTROLLER.get());
            this.arrow = gui.getRecipeArrow();
        }

        @Override
        public RecipeType<RecipeHolder<PolarRecipe>> getRecipeType() {
            return TYPE;
        }

        @Override
        public Component getTitle() {
            return Component.translatable("multiblock.ae2_gvt.twinstar_machine");
        }

        @Override
        public int getWidth() {
            return WIDTH;
        }

        @Override
        public int getHeight() {
            return HEIGHT;
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<PolarRecipe> holder, IFocusGroup focuses) {
            PolarRecipe r = holder.value();
            int inputs = r.ingredients().size() + r.keys().size();
            int slot = 0;
            for (SizedIngredient item : r.ingredients()) {
                slot(builder, RecipeIngredientRole.INPUT, slot++, inputs).setCustomRenderer(VanillaTypes.ITEM_STACK, CountedItemRenderer.INSTANCE)
                        .addItemStacks(Arrays.stream(item.ingredient().getItems()).map(s -> s.copyWithCount(item.count())).toList());
            }
            for (GenericStack key : r.keys()) addKey(slot(builder, RecipeIngredientRole.INPUT, slot++, inputs), key);
            slot = 0;
            for (GenericStack key : r.results()) addKey(slot(builder, RecipeIngredientRole.OUTPUT, slot++, r.results().size()), key);
        }

        private static IRecipeSlotBuilder slot(IRecipeLayoutBuilder builder, RecipeIngredientRole role, int index, int count) {
            int x = role == RecipeIngredientRole.INPUT ? Math.max(0, COLUMNS - count) * SLOT : OUT_X;
            int y = (ROWS - Math.ceilDiv(count, COLUMNS)) * SLOT / 2;
            return builder.addSlot(role, x + 1 + (index % COLUMNS) * SLOT, y + 1 + (index / COLUMNS) * SLOT)
                    .setStandardSlotBackground();
        }

        @SuppressWarnings("unchecked")
        private static void addKey(IRecipeSlotBuilder slot, GenericStack stack) {
            int count = (int) Math.min(Integer.MAX_VALUE, stack.amount());
            if (stack.what() instanceof AEFluidKey fluid) {
                slot.setFluidRenderer(count, false, 16, 16).addIngredient(NeoForgeTypes.FLUID_STACK, fluid.toStack(count));
            } else if (stack.what() instanceof AEItemKey || stack.what() instanceof GravitonKey) {
                var shown = stack.what() instanceof AEItemKey item ? item.toStack(count) : Gravitons.shown(stack);
                slot.setCustomRenderer(VanillaTypes.ITEM_STACK, CountedItemRenderer.INSTANCE).addItemStacks(List.of(shown));
            } else {
                var type = ForeignKeyTypes.of(stack.what());
                if (type == null) slot.addIngredient(KeyIngredient.TYPE, stack);
                else slot.addIngredient((mezz.jei.api.ingredients.IIngredientType<Object>) type, stack.what());
            }
            slot.addRichTooltipCallback((view, tip) -> tip.add(RecipeNumbers.exact(stack.amount())));
        }

        @Override
        public void draw(RecipeHolder<PolarRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
            arrow.draw(g, ARROW_X, (ROWS * SLOT - 17) / 2);
            var recipe = holder.value();
            Component info = Component.translatable("gui.ae2_gvt.polar.recipe", RecipeNumbers.compact(recipe.energy()), recipe.time());
            RecipeNumbers.drawLine(g, info, 0, ROWS * SLOT + 3, WIDTH - 14, 0xff404040);
        }
    }
}
