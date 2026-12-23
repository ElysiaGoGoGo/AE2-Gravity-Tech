package com.lumina.ae2_gvt.twinstar_machine.client;

import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.client.LateEffects;
import com.lumina.ae2_gvt.hole.GravityHole;
import com.lumina.ae2_gvt.hole.GravityHoleBlockEntity;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** All coordinates below are relative to the empty cell halfway between the two real holes. */
@EventBusSubscriber(modid = AE2GravityTech.MODID, value = Dist.CLIENT)
public final class TwinStarMachineRenderer implements BlockEntityRenderer<PolarControllerBlockEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final ResourceLocation LIGHTS = ResourceLocation.fromNamespaceAndPath(AE2GravityTech.MODID,
            "textures/block/twinstar_machine/polar_controller.png");
    private static final int GOLD = 0xf7ba56, ICE = 0x52c7f9;

    @SubscribeEvent
    static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TwinStarMachine.CONTROLLER_ENTITY.get(),
                context -> LateEffects.wrap(new TwinStarMachineRenderer()));
    }

    /** World position for drawing and centre-relative offset for clipping the lens to the cavity. */
    public record Star(Vec3 position, Vec3 offset, float discRadius, float discTurn) {}

    /** Seen through the front glass, the black hole sits on the left and the white on the right. */
    private static Direction holeSide(Direction front, boolean white) {
        return white ? front.getCounterClockWise() : front.getClockWise();
    }

    public static Star containedStar(Level level, GravityHoleBlockEntity hole, float partial) {
        int sign = hole.isWhite() ? 1 : -1;
        for (Direction front : Direction.Plane.HORIZONTAL) {
            var center = hole.getBlockPos().relative(holeSide(front, hole.isWhite()), -1);
            var pos = center.below(2).relative(front, 2);
            if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof PolarControllerBlockEntity be)
                    || !be.formed() || be.front() != front) continue;
            var frame = be.orbit(partial);
            // Match the renderer's Y rotation. Local +Z faces the window.
            double x = frame.x() * front.getStepZ() + frame.z() * front.getStepX();
            double z = frame.z() * front.getStepZ() - frame.x() * front.getStepX();
            Vec3 offset = new Vec3(sign * x, sign * frame.y(), sign * z);
            return new Star(Vec3.atCenterOf(center).add(offset), offset, frame.discRadius(), -sign * frame.discTurn());
        }
        // Wait for the controller chunk instead of projecting an unbounded lens at the real block.
        return null;
    }

    @Override
    public AABB getRenderBoundingBox(PolarControllerBlockEntity be) {
        return new AABB(be.center()).inflate(2.1);
    }

    @Override
    public void render(PolarControllerBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        var level = be.getLevel();
        var center = be.center();
        if (level == null || !level.hasChunkAt(center)) return;
        var blackPos = center.relative(holeSide(be.front(), false));
        var whitePos = center.relative(holeSide(be.front(), true));
        if (!level.hasChunkAt(blackPos) || !level.hasChunkAt(whitePos)) return;
        boolean black = level.getBlockState(blackPos).is(GravityHole.BLACK_HOLE.get());
        boolean white = level.getBlockState(whitePos).is(GravityHole.WHITE_HOLE.get());
        boolean formed = be.formed() && black && white;
        if (!formed && black == white) return;

        double now = level.getGameTime() + partial;
        float forming = be.formationAge(now);
        float preview = be.previewAge(now);
        boolean running = formed && preview >= 0 && preview < PolarControllerBlockEntity.PREVIEW_TICKS;
        var orbit = formed ? be.orbit(partial) : null;
        float activity = formed ? orbit.activity() : 0;
        float age = running ? preview % 50 : forming;
        boolean pulse = formed && age >= 0 && age < PolarControllerBlockEntity.PULSE_TICKS;
        float pulsePower = running ? activity : 1;
        float flash = pulse ? pulsePower * Mth.clamp(1 - Math.abs(age - 10) / 4, 0, 1) : 0;
        float ramp = formed ? Mth.clamp(forming / 12, 0, 1) : 1;
        float motion = activity;
        float turn = formed ? orbit.capTurn() : 0;
        if (!running && pulse) {
            motion = Mth.clamp(Math.min(forming, PolarControllerBlockEntity.PULSE_TICKS - forming) / 4, 0, 1);
            turn += Mth.PI * forming / PolarControllerBlockEntity.PULSE_TICKS;
        }
        float intensity = (0.23f + 0.31f * activity) * ramp + 0.44f * flash;

        pose.pushPose();
        pose.translate(center.getX() - be.getBlockPos().getX() + 0.5, 2.5,
                center.getZ() - be.getBlockPos().getZ() + 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-be.front().toYRot()));
        var p = pose.last();
        var lights = buffers.getBuffer(RenderType.entityTranslucentEmissive(LIGHTS));
        boolean blocked = formed && !running && be.state() == PolarControllerBlockEntity.State.BLOCKED;
        float lampPower = running ? intensity : switch (be.state()) {
            case NO_POWER -> 0.47f + 0.46f * Mth.sin((float) (now % 60) * Mth.TWO_PI / 60);
            case PAUSED -> 0.03f;
            case BLOCKED -> 1;
            default -> intensity;
        };
        if (black) lamp(lights, p, false, lampPower);
        if (white) lamp(lights, p, true, lampPower);

        var v = buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE));
        if (blocked) {
            for (int i : new int[]{-1, 1}) {
                float y = -2 + i * 0.16f;
                vertex(v, p, -0.09f, y, 2.508f, 0xffaa22, 1, 0, 0);
                vertex(v, p, 0, y + 0.12f, 2.508f, 0xffaa22, 1, 0, 1);
                vertex(v, p, 0.09f, y, 2.508f, 0xffaa22, 1, 1, 1);
                vertex(v, p, 0, y - 0.12f, 2.508f, 0xffaa22, 1, 1, 0);
            }
        }
        float wave = pulse ? Mth.clamp((age - 7) / 10, 0, 1) : 0;
        if (black && level.getBlockState(center.below(2)).is(TwinStarMachine.CAP.get()))
            cap(v, p, -1, GOLD, intensity, turn, motion, wave);
        if (white && level.getBlockState(center.above(2)).is(TwinStarMachine.CAP.get()))
            cap(v, p, 1, ICE, intensity, -turn, motion, wave);
        if (formed) {
            // Tint without writing depth. The native disc pass still sees the opaque shell behind the window.
            vertex(v, p, -1.48f, -1.48f, 2.498f, 0x68a0ef, 0.055f, 0, 0);
            vertex(v, p, -1.48f, 1.48f, 2.498f, 0x68a0ef, 0.055f, 0, 1);
            vertex(v, p, 1.48f, 1.48f, 2.498f, 0x68a0ef, 0.055f, 1, 1);
            vertex(v, p, 1.48f, -1.48f, 2.498f, 0x68a0ef, 0.055f, 1, 0);
            new TwinStarPulse(buffers, p).draw(orbit, now, pulse ? age : -1, pulsePower, flash, ramp, GOLD, ICE);
        }
        pose.popPose();
    }

    /** Two independently lit regions of the original 16x16 controller artwork. */
    private static void lamp(VertexConsumer v, PoseStack.Pose p, boolean upper, float intensity) {
        float t = upper ? 3 / 16f : 0.5f, b = upper ? 0.5f : 13 / 16f;
        float l = 3 / 16f, r = 1 - l;
        float alpha = 0.38f + 0.62f * intensity;
        vertex(v, p, l - 0.5f, -1.5f - t, 2.503f, 0xffffff, alpha, l, t);
        vertex(v, p, l - 0.5f, -1.5f - b, 2.503f, 0xffffff, alpha, l, b);
        vertex(v, p, r - 0.5f, -1.5f - b, 2.503f, 0xffffff, alpha, r, b);
        vertex(v, p, r - 0.5f, -1.5f - t, 2.503f, 0xffffff, alpha, r, t);
    }

    /** The two tracks follow the collar's octagon, including the moving marks above each flat. */
    private static void cap(VertexConsumer v, PoseStack.Pose p, int sign, int color, float power,
                            float turn, float motion, float wave) {
        float y = sign * 2.506f;
        for (int band = 0; band < 2; band++) {
            float radius = band == 0 ? 0.76f : 1.04f;
            float angle = band == 0 ? turn : -turn;
            float step = angle * 4 / Mth.PI;
            int side = Mth.floor(step);
            for (int k = 0; k < 8; k++) {
                float a = k * Mth.PI / 4;
                float strength = 0.6f + 0.4f * Mth.cos(2 * (a - Mth.PI / 8 - angle));
                segment(v, p, y, a, radius, 0.014f + 0.009f * motion, 0, 1, color, power * strength);
                if (motion > 0 && (k & 1) == 0) {
                    float position = 2 * (step - side) - 1;
                    float normal = a + (side & 7) * Mth.PI / 4;
                    segment(v, p, y + sign * 0.066f, normal, radius, 0.072f, position, 0.092f, color, motion);
                }
            }
        }
        if (wave > 0 && wave < 1) {
            float alpha = motion * Mth.sin(wave * Mth.PI);
            for (int k = 0; k < 8; k++) {
                segment(v, p, y + sign * 0.024f, k * Mth.PI / 4, 0.46f + 0.84f * wave,
                        0.037f, 0, 1, color, alpha);
            }
        }
    }

    // Position and half-length are fractions of one half-side. tan(pi / 8) converts the apothem to that length.
    private static void segment(VertexConsumer v, PoseStack.Pose p, float y, float angle, float radius, float width,
                                float position, float length, int color, float alpha) {
        float x = Mth.cos(angle), z = Mth.sin(angle);
        float a = (position - length) * 0.414214f, b = (position + length) * 0.414214f;
        float inner = radius - width, outer = radius + width;
        vertex(v, p, inner * (x - a * z), y, inner * (z + a * x), color, alpha, 0, 0);
        vertex(v, p, outer * (x - a * z), y, outer * (z + a * x), color, alpha, 0, 1);
        vertex(v, p, outer * (x - b * z), y, outer * (z + b * x), color, alpha, 1, 1);
        vertex(v, p, inner * (x - b * z), y, inner * (z + b * x), color, alpha, 1, 0);
    }

    private static void vertex(VertexConsumer v, PoseStack.Pose p, float x, float y, float z, int rgb,
                               float alpha, float u, float t) {
        v.addVertex(p, x, y, z).setColor(rgb >> 16, rgb >> 8 & 255, rgb & 255, (int) (255 * alpha))
                .setUv(u, t).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(p, 0, 0, 1);
    }
}
