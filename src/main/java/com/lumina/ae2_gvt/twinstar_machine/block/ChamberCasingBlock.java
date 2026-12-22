package com.lumina.ae2_gvt.twinstar_machine.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

public final class ChamberCasingBlock extends Block {
    // 0 = wall, 1..9 = row-major cap tiles (5 is trim alone). Only the formed look exposes them.
    public static final IntegerProperty TILE = IntegerProperty.create("tile", 0, 9);
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");

    public ChamberCasingBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(TILE, 0).setValue(FORMED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(TILE, FORMED);
    }
}
