package com.lumina.ae2_gvt.twinstar_machine.client;

import java.util.List;

import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/**
 * Pick the exposed edges in each face's own UV space. The frame uses cutout_mipped so that the
 * transparent centre leaves the depth buffer clear for the native holes drawn after particles.
 */
@EventBusSubscriber(modid = AE2GravityTech.MODID, value = Dist.CLIENT)
public final class SpacetimeGlassModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<Integer> NEIGHBORS = new ModelProperty<>();
    private final BakedModel[] tiles;

    private SpacetimeGlassModel(BakedModel[] tiles) {
        super(tiles[15]);
        this.tiles = tiles;
    }

    private static ModelResourceLocation tile(int mask) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID,
                "block/twinstar_machine/spacetime_glass_" + mask));
    }

    @SubscribeEvent
    static void register(ModelEvent.RegisterAdditional event) {
        for (int i = 0; i < 15; i++) event.register(tile(i));
    }

    @SubscribeEvent
    static void bake(ModelEvent.ModifyBakingResult event) {
        var models = event.getModels();
        var id = BlockModelShaper.stateToModelLocation(TwinStarMachine.GLASS.get().defaultBlockState());
        BakedModel[] tiles = new BakedModel[16];
        for (int i = 0; i < 15; i++) tiles[i] = models.get(tile(i));
        tiles[15] = models.get(id);
        models.put(id, new SpacetimeGlassModel(tiles));
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        int neighbors = 0;
        for (Direction d : Direction.values())
            if (level.getBlockState(pos.relative(d)).is(state.getBlock())) neighbors |= 1 << d.ordinal();
        return data.derive().with(NEIGHBORS, neighbors).build();
    }

    private static int edge(int neighbors, Direction d, int bit) {
        return (neighbors & (1 << d.ordinal())) == 0 ? bit : 0;
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
        Integer neighbors = data.get(NEIGHBORS);
        if (side == null || neighbors == null) return super.getQuads(state, side, random, data, type);
        Direction up = side == Direction.UP ? Direction.NORTH : side == Direction.DOWN ? Direction.SOUTH : Direction.UP;
        Direction right = side.getAxis().isVertical() ? Direction.EAST : side.getCounterClockWise();
        int mask = edge(neighbors, up, 1) | edge(neighbors, right, 2)
                | edge(neighbors, up.getOpposite(), 4) | edge(neighbors, right.getOpposite(), 8);
        return tiles[mask].getQuads(state, side, random, data, type);
    }
}
