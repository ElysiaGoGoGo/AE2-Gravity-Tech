package com.lumina.ae2_gvt.twinstar_machine;

import java.util.List;

import appeng.api.AECapabilities;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import appeng.menu.implementations.MenuTypeBuilder;
import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.menus.Menus;
import com.lumina.ae2_gvt.twinstar_machine.block.ChamberCasingBlock;
import com.lumina.ae2_gvt.twinstar_machine.block.ChamberPanelBlock;
import com.lumina.ae2_gvt.twinstar_machine.block.PolarControllerBlock;
import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import com.lumina.ae2_gvt.twinstar_machine.command.TwinStarCommands;
import com.lumina.ae2_gvt.twinstar_machine.menu.PolarControllerMenu;
import com.lumina.ae2_gvt.twinstar_machine.recipe.PolarRecipe;
import com.lumina.ae2_gvt.twinstar_machine.structure.TwinStarStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TwinStarMachine {
    public static final DeferredBlock<ChamberCasingBlock> GRAVITY = AE2GravityTech.BLOCKS.registerBlock(
            "gravity_casing", ChamberCasingBlock::new, metal(MapColor.COLOR_BLACK));
    public static final DeferredBlock<ChamberCasingBlock> ANTIGRAVITY = AE2GravityTech.BLOCKS.registerBlock(
            "antigravity_casing", ChamberCasingBlock::new, metal(MapColor.SNOW));
    public static final DeferredBlock<Block> DEFLECTOR = panel("gravity_deflector", MapColor.COLOR_BLACK);
    public static final DeferredBlock<Block> ANTI_DEFLECTOR = panel("antigravity_deflector", MapColor.SNOW);
    public static final DeferredBlock<Block> RING = panel("paradox_ring", MapColor.COLOR_PURPLE);
    public static final DeferredBlock<TransparentBlock> GLASS = AE2GravityTech.BLOCKS.registerBlock(
            "spacetime_glass", TransparentBlock::new, BlockBehaviour.Properties.of().strength(2.2f, 11)
                    .sound(SoundType.GLASS).noOcclusion().isValidSpawn((s, l, p, e) -> false)
                    .isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false));
    public static final DeferredBlock<Block> ARRAY = panel("gravity_array", MapColor.SNOW);
    public static final DeferredBlock<Block> COUPLER = panel("polar_coupler", MapColor.COLOR_PURPLE);
    public static final DeferredBlock<Block> CAP = AE2GravityTech.BLOCKS.registerSimpleBlock(
            "singularity_cap", metal(MapColor.METAL));
    public static final DeferredBlock<PolarControllerBlock> CONTROLLER = AE2GravityTech.BLOCKS.registerBlock(
            "polar_controller", PolarControllerBlock::new, metal(MapColor.COLOR_BLACK));

    public static final List<DeferredBlock<? extends Block>> PARTS = List.of(GRAVITY, ANTIGRAVITY,
            DEFLECTOR, ANTI_DEFLECTOR, RING, GLASS, ARRAY, COUPLER, CAP, CONTROLLER);

    private static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AE2GravityTech.MODID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PolarControllerBlockEntity>> CONTROLLER_ENTITY =
            TYPES.register("polar_controller", () -> BlockEntityType.Builder.of(
                    PolarControllerBlockEntity::new, CONTROLLER.get()).build(null));

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "twinstar_machine");
    public static final DeferredHolder<MenuType<?>, MenuType<PolarControllerMenu>> MENU = Menus.MENUS.register("polar_controller",
            () -> MenuTypeBuilder.create(PolarControllerMenu::new, PolarControllerBlockEntity.class)
                    .buildUnregistered(CONTROLLER.getId()));
    private static final DeferredRegister<RecipeType<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_TYPE, AE2GravityTech.MODID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, AE2GravityTech.MODID);
    public static final DeferredHolder<RecipeType<?>, RecipeType<PolarRecipe>> RECIPE =
            RECIPES.register(ID.getPath(), () -> RecipeType.simple(ID));
    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<PolarRecipe>> SERIALIZER =
            SERIALIZERS.register(ID.getPath(), PolarRecipe.Serializer::new);

    private TwinStarMachine() {}

    private static void capabilities(RegisterCapabilitiesEvent event) {
        var type = CONTROLLER_ENTITY.get();
        event.registerBlockEntity(AECapabilities.CRAFTING_MACHINE, type, (be, ctx) -> be);
        event.registerBlockEntity(AECapabilities.GENERIC_INTERNAL_INV, type, (be, ctx) -> be.getInputs());
        event.registerBlockEntity(AECapabilities.ME_STORAGE, type, (be, ctx) -> be.getInputs());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, type, (be, ctx) -> be.getPipeHandler());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, type, (be, ctx) -> be.getFluidHandler());
    }

    private static BlockBehaviour.Properties metal(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(3, 11).sound(SoundType.METAL);
    }

    private static DeferredBlock<Block> panel(String id, MapColor color) {
        return AE2GravityTech.BLOCKS.registerBlock(id, ChamberPanelBlock::new,
                metal(color).lightLevel(s -> 5));
    }

    public static void register(IEventBus bus) {
        for (var part : PARTS) AE2GravityTech.ITEMS.registerSimpleBlockItem(part.getId().getPath(), part);
        TYPES.register(bus);
        RECIPES.register(bus);
        SERIALIZERS.register(bus);
        bus.addListener(TwinStarMachine::capabilities);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            Upgrades.add(AEItems.SPEED_CARD, CONTROLLER.get(), PolarControllerBlockEntity.MAX_SPEED_CARDS);
            appeng.blockentity.AEBaseBlockEntity.registerBlockEntityItem(CONTROLLER_ENTITY.get(), CONTROLLER.get().asItem());
        }));
        TwinStarStructure.register();
        if (!FMLEnvironment.production) NeoForge.EVENT_BUS.addListener(TwinStarCommands::register);
    }
}
