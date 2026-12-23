package com.lumina.ae2_gvt.twinstar_machine.client;

import com.lumina.ae2_gvt.twinstar_machine.TwinStarOrbit;
import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;

/** Continuous coupling and live pulses in chamber space, without writing into the holes' depth buffer. */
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

    void draw(TwinStarOrbit.Frame orbit, double now, float age, float pulsePower, float flash,
              float ramp, int gold, int ice) {
        float strength = 0.3f + 0.7f * orbit.activity();
        float remaining = PolarControllerBlockEntity.PULSE_TICKS - age;
        float pulse = age < 0 ? 0 : pulsePower * Math.min(1, Math.min(age / 3, remaining / 9));
        float reach = age < 0 ? 0 : pulsePower * Math.min(1, Math.min(age / 8, remaining / 12));
        float power = Mth.lerp(pulse, 0.75f * strength * ramp, 1);
        float twist = (float) ((now * 0.22) % (2 * Math.PI));
        for (int sign = -1; sign <= 1; sign += 2) {
            arc(orbit, sign, sign < 0 ? gold : ice, twist, 0.7f + 0.3f * reach, power);
            if (pulse > 0) bridge(sign, age, pulse);
        }
        glow(0, 0, 0, 0.22f, 0.22f, VIOLET, 0.55f * strength * ramp);
        glow(0, 0, 0, 0.065f, 0.065f, 0xffedff, strength * ramp);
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
                glow(x, y, z, 0.053f, 0.033f, 0xdecaff, (1 - t) * pulsePower);
            }
        }
    }

    /** The main strand and its thinner companion leave the rim together and meet again at the focus. */
    private void arc(TwinStarOrbit.Frame orbit, int sign, int color, float phase, float reach, float power) {
        // Use the horizontal radius even when one star passes directly behind the other.
        // The two strands leave opposite rims above and below the orbital plane.
        float x = sign * (float) orbit.x(), z = sign * (float) orbit.z();
        float radius = Mth.sqrt(x * x + z * z);
        float ux = x / radius, uz = z / radius;
        float ax = x - 0.12f * ux + 0.17f * uz;
        float ay = sign * 0.28f;
        float az = z - 0.12f * uz - 0.17f * ux;
        x = ax;
        z = az;
        float y = ay, sx = ax, sy = ay, sz = az;
        for (int i = 1; i <= 16; i++) {
            float t = reach * i / 16;
            float bend = Mth.sin(Mth.PI * t);
            float nx = ax * (1 - t) + uz * 0.17f * bend;
            float ny = ay * (1 - t) + sign * 0.18f * bend;
            float nz = az * (1 - t) - ux * 0.17f * bend;
            float twist = 5 * t - phase;
            float sweep = 0.14f * bend * Mth.cos(twist);
            float nsx = nx + uz * sweep;
            float nsy = ny + sign * 0.14f * bend * Mth.sin(twist);
            float nsz = nz - ux * sweep;
            strand(x, y, z, nx, ny, nz, 0.014f, color, power);
            strand(sx, sy, sz, nsx, nsy, nsz, 0.007f, color, power * 0.55f);
            x = nx;
            y = ny;
            z = nz;
            sx = nsx;
            sy = nsy;
            sz = nsz;
        }
        glow(x, y, z, 0.12f, 0.14f, color, power * 0.62f);
        glow(x, y, z, 0.045f, 0.054f, 0xfffcf1, power);
    }

    /** Keep the ribbon perpendicular to each segment as seen through the front window. */
    private void strand(float x, float y, float z, float nx, float ny, float nz, float width, int color, float power) {
        float dx = ny - y, dy = x - nx;
        float scale = width / Math.max(0.001f, Mth.sqrt(dx * dx + dy * dy));
        beam(x, y, z, nx, ny, nz, dx * scale, dy * scale, color, power, power);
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
