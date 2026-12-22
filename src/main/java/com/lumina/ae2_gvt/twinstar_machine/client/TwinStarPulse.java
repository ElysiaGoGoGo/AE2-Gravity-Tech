package com.lumina.ae2_gvt.twinstar_machine.client;

import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;

/** One live pulse in chamber space. Add light behind the glass without writing into the holes' depth buffer. */
final class TwinStarPulse {
    private static final int VIOLET = 0xad76fd;
    private static final RenderType GLOW = RenderType.create("ae2_gvt_twinstar_pulse", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 32768, false, false, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LIGHTNING_SHADER)
                    .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    private final VertexConsumer vertices;
    private final PoseStack.Pose pose;

    TwinStarPulse(MultiBufferSource buffers, PoseStack.Pose pose) {
        vertices = buffers.getBuffer(GLOW);
        this.pose = pose;
    }

    void draw(float age, float flash, int gold, int ice) {
        float remaining = PolarControllerBlockEntity.PULSE_TICKS - age;
        float reach = Math.min(1, Math.min(age / 8, remaining / 12));
        float power = Math.min(1, Math.min(age / 3, remaining / 9));
        for (int sign = -1; sign <= 1; sign += 2) {
            arc(sign, sign < 0 ? gold : ice, age, reach, power);
            bridge(sign, age, power);
        }
        if (flash > 0) {
            glow(0, 0, 0, 0.33f, 0.25f, VIOLET, 0.54f * flash);
            glow(0, 0, 0, 0.12f, 0.12f, 0xffedff, flash);
            glow(0, 0, 0, 0.49f * flash, 0.036f, 0xe5ccff, flash);
            glow(0, 0, 0, 0.036f, 0.29f * flash, 0xe5ccff, flash);
        }
        if (age > 9 && age < 21) {
            // A few fading sparks carry the pulse out of the focus as the arcs withdraw.
            float t = (age - 9) / 12;
            float r = 0.86f * t * (2 - t);
            for (int i = 0; i < 10; i++) {
                float a = i * Mth.TWO_PI / 10 + 0.48f * t;
                float x = r * Mth.cos(a), y = 0.45f * r * Mth.sin(a), z = 0.35f * r * Mth.cos(3 * a);
                glow(x, y, z, 0.053f, 0.033f, 0xdecaff, 1 - t);
            }
        }
    }

    /** The main strand and its thinner companion leave the rim together and meet again at the focus. */
    private void arc(int sign, int color, float age, float reach, float power) {
        float x = sign * 0.24f, y = sign * 0.86f, z = 0.38f;
        float sx = x, sz = z;
        for (int i = 1; i <= 16; i++) {
            float t = reach * i / 16;
            float bend = Mth.sin(Mth.PI * t);
            float nx = sign * (0.24f * (1 - t) + 0.12f * bend);
            float ny = sign * 0.86f * (1 - t);
            float nz = 0.38f * (1 - t * t);
            float twist = 5 * t - age * 0.22f;
            float nsx = nx + sign * 0.14f * bend * Mth.cos(twist);
            float nsz = nz + 0.14f * bend * Mth.sin(twist);
            beam(x, y, z, nx, ny, nz, 0.014f, 0, color, power, power);
            beam(sx, y, sz, nsx, ny, nsz, 0.007f, 0, color, power * 0.55f, power * 0.55f);
            x = nx;
            y = ny;
            z = nz;
            sx = nsx;
            sz = nsz;
        }
        glow(x, y, z, 0.12f, 0.14f, color, power * 0.62f);
        glow(x, y, z, 0.045f, 0.054f, 0xfffcf1, power);
    }

    /** Sweep just the moving section of the front half-ring. Its leading edge stops short of the glass. */
    private void bridge(int sign, float age, float power) {
        float wall = sign * 1.49f;
        beam(wall, 0, -0.34f, wall, 0, 0.34f, 0, 0.024f, VIOLET, power, power);
        float head = age / 9;
        float start = Math.max(0, head - 0.42f), end = Math.min(1, head);
        if (start >= end) return;
        float x = sign * 1.45f * Mth.cos(start * Mth.HALF_PI), z = 1.45f * Mth.sin(start * Mth.HALF_PI);
        float alpha = 0;
        for (int i = 1; i <= 12; i++) {
            float t = Mth.lerp(i / 12f, start, end);
            float nx = sign * 1.45f * Mth.cos(t * Mth.HALF_PI), nz = 1.45f * Mth.sin(t * Mth.HALF_PI);
            float next = power * (1 - (head - t) / 0.42f);
            beam(x, 0, z, nx, 0, nz, 0, 0.015f, VIOLET, alpha, next);
            x = nx;
            z = nz;
            alpha = next;
        }
        glow(x, 0, z, 0.15f, 0.11f, VIOLET, alpha * 0.7f);
        glow(x, 0, z, 0.068f, 0.04f, 0xf1deff, alpha);
    }

    /** A fine core with a softer falloff on either side. The two ends may have different brightness. */
    private void beam(float x, float y, float z, float nx, float ny, float nz, float dx, float dy,
                      int color, float alpha, float next) {
        point(x - dx, y - dy, z, color, alpha);
        point(x + dx, y + dy, z, color, alpha);
        point(nx + dx, ny + dy, nz, color, next);
        point(nx - dx, ny - dy, nz, color, next);
        for (int side = -1; side <= 1; side += 2) {
            float u = dx * side, v = dy * side;
            point(x + u, y + v, z, color, 0.32f * alpha);
            point(x + 7 * u, y + 7 * v, z, color, 0);
            point(nx + 7 * u, ny + 7 * v, nz, color, 0);
            point(nx + u, ny + v, nz, color, 0.32f * next);
        }
    }

    private void glow(float x, float y, float z, float rx, float ry, int color, float alpha) {
        for (int i = 0; i < 4; i++) {
            float a = Mth.HALF_PI * i;
            float u = Mth.cos(a), v = Mth.sin(a);
            point(x, y, z, color, alpha);
            point(x + rx * u, y + ry * v, z, color, 0);
            point(x + rx * (u - v) * 0.7071f, y + ry * (u + v) * 0.7071f, z, color, 0);
            point(x - rx * v, y + ry * u, z, color, 0);
        }
    }

    private void point(float x, float y, float z, int rgb, float alpha) {
        vertices.addVertex(pose, x, y, z).setColor(rgb >> 16, rgb >> 8 & 255, rgb & 255, (int) (255 * alpha));
    }
}
