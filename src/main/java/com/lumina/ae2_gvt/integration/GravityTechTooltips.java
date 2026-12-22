package com.lumina.ae2_gvt.integration;

import appeng.api.integrations.igtooltip.ClientRegistration;
import appeng.api.integrations.igtooltip.CommonRegistration;
import appeng.api.integrations.igtooltip.TooltipProvider;
import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.blockentities.EnergyPortBlockEntity;
import com.lumina.ae2_gvt.blockentities.FusionControllerBlockEntity;
import com.lumina.ae2_gvt.blockentities.PowerGeneratorBlockEntity;
import com.lumina.ae2_gvt.blocks.EnergyPortBlock;
import com.lumina.ae2_gvt.blocks.FusionController;
import com.lumina.ae2_gvt.blocks.GeneratorBlock;
import com.lumina.ae2_gvt.hole.GravityHoleBlock;
import com.lumina.ae2_gvt.hole.GravityHoleBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * What Jade, WTHIT and the like show of our generators, the fusion controller and the black and white holes besides what AE2 adds (the device state): the
 * FE a generator makes, the controller's temperature and its FE. Loaded as a service (see META-INF/services), through AE2's own
 * tooltip registration, so it works with whichever of them is installed.
 */
public class GravityTechTooltips implements TooltipProvider {
    private static final ResourceLocation GENERATOR = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "generator");
    private static final ResourceLocation PORT = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "energy_port");
    private static final ResourceLocation FUSION = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "fusion");
    private static final ResourceLocation HOLE = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID, "gravity_hole");

    @Override
    public void registerCommon(CommonRegistration registration) {
        registration.addBlockEntityData(HOLE, GravityHoleBlockEntity.class, (player, be, tag) -> tag.putLong("nutrients", be.nutrients()));
        registration.addBlockEntityData(GENERATOR, PowerGeneratorBlockEntity.class, (player, be, tag) -> {
            tag.putLong("output", be.lastOutput());
            tag.putInt("burn", be.burnTicks());
        });
        registration.addBlockEntityData(PORT, EnergyPortBlockEntity.class, (player, be, tag) -> {
            var controller = be.controller();
            if (controller != null) {
                if (controller.energyPort().canExtract()) {
                    tag.putLong("out", controller.energyOut());
                    tag.putLong("stored_out", controller.outFe());
                }
                tag.putLong("in", controller.energyIn());
                tag.putLong("stored", controller.storedFe());
            }
        });
        registration.addBlockEntityData(FUSION, FusionControllerBlockEntity.class, (player, be, tag) -> {
            tag.putDouble("temperature", be.temperature());
            tag.putLong("in", be.energyIn());
            tag.putLong("out", be.energyOut());
            tag.putLong("stored", be.storedFe());
            tag.putLong("stored_out", be.outFe());
            tag.putBoolean("formed", be.getBlockState().getValue(FusionController.FORMED));
        });
    }

    @Override
    public void registerClient(ClientRegistration registration) {
        registration.addBlockEntityBody(GravityHoleBlockEntity.class, GravityHoleBlock.class, HOLE, (be, context, tooltip) -> {
            var data = context.serverData();
            if (data.contains("nutrients"))
                tooltip.addLine(Component.translatable("ae2_gvt.tooltip.hole.nutrients", String.format("%,d", data.getLong("nutrients"))));
        });
        registration.addBlockEntityBody(PowerGeneratorBlockEntity.class, GeneratorBlock.class, GENERATOR, (be, context, tooltip) -> {
            var data = context.serverData();
            if (!data.contains("output"))
                return;
            tooltip.addLine(data.getLong("output") > 0
                    ? Component.translatable("ae2_gvt.tooltip.generator.output", String.format("%,d", data.getLong("output")))
                    : Component.translatable("ae2_gvt.tooltip.generator.idle"));
        });
        registration.addBlockEntityBody(EnergyPortBlockEntity.class, EnergyPortBlock.class, PORT, (be, context, tooltip) -> {
            var data = context.serverData();
            if (!data.contains("in"))
                return;
            if (data.contains("out"))
                tooltip.addLine(Component.translatable("ae2_gvt.tooltip.fusion.out", String.format("%,d", data.getLong("out")),
                        String.format("%,d", data.getLong("stored_out"))));
            tooltip.addLine(Component.translatable("ae2_gvt.tooltip.fusion.in", String.format("%,d", data.getLong("in")),
                    String.format("%,d", data.getLong("stored"))));
        });
        registration.addBlockEntityBody(FusionControllerBlockEntity.class, FusionController.class, FUSION, (be, context, tooltip) -> {
            var data = context.serverData();
            if (!data.contains("temperature") || !data.getBoolean("formed"))
                return;
            tooltip.addLine(Component.translatable("ae2_gvt.tooltip.fusion.temperature", String.format("%,d", Math.round(data.getDouble("temperature")))));
            tooltip.addLine(Component.translatable("ae2_gvt.tooltip.fusion.in", String.format("%,d", data.getLong("in")),
                    String.format("%,d", data.getLong("stored"))));
            tooltip.addLine(Component.translatable("ae2_gvt.tooltip.fusion.out", String.format("%,d", data.getLong("out")),
                    String.format("%,d", data.getLong("stored_out"))));
        });
    }
}
