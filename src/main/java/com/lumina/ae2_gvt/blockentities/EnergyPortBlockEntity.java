package com.lumina.ae2_gvt.blockentities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** FE storage belongs to the formed controller. Rebinding invalidates the cable's cached capability. */
public class EnergyPortBlockEntity extends BlockEntity {
    private @Nullable ChamberControllerBlockEntity controller;

    public EnergyPortBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntities.ENERGY_PORT.get(), pos, state);
    }

    public @Nullable ChamberControllerBlockEntity controller() {
        return controller == null || controller.isRemoved() ? null : controller;
    }

    void attach(@Nullable ChamberControllerBlockEntity controller) {
        if (this.controller == controller) return;
        this.controller = controller;
        if (level != null && !isRemoved()) level.invalidateCapabilities(worldPosition);
    }

    void detach(ChamberControllerBlockEntity owner) {
        if (controller == owner) attach(null);
    }
}
