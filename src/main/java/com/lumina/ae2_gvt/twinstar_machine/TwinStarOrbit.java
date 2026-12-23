package com.lumina.ae2_gvt.twinstar_machine;

/** One client-side clock for the two holes and the light between them. Angles are in radians. */
public final class TwinStarOrbit {
    private static final double IDLE_STEP = Math.TAU / 300, RUNNING_STEP = Math.TAU / 20;
    // The disc shader has three arms and advances their phase by two radians per second.
    private static final double DISC_STEP = 2.0 / (3 * 20);

    private int charge;
    private double previous, activity;
    private double angle, step;
    private double disc, discStep;
    private double cap, capStep;

    public TwinStarOrbit(long runningTicks) {
        for (int i = 0; i < Math.min(40, runningTicks); i++) tick(true);
    }

    public void tick(boolean running) {
        // 40 ticks up, 80 down. Reversing direction preserves both position and speed.
        previous = activity;
        charge = running ? Math.min(80, charge + 2) : Math.max(0, charge - 1);
        double t = charge / 80.0;
        activity = t * t * (3 - 2 * t);
        double mean = (previous + activity) / 2;
        step = IDLE_STEP + (RUNNING_STEP - IDLE_STEP) * mean;
        discStep = DISC_STEP * (1 + 2 * mean);
        capStep = Math.TAU / 100 * mean;
        angle = (angle + step) % Math.TAU;
        disc = (disc + discStep) % Math.TAU;
        cap = (cap + capStep) % Math.TAU;
    }

    /** Sample without advancing, even when the renderer draws the same tick in several passes. */
    public Frame sample(float partial) {
        double a = previous + (activity - previous) * partial;
        double phase = angle - step * (1 - partial);
        double radius = 0.85 - 0.40 * a;
        return new Frame(radius * Math.cos(phase), 0, radius * Math.sin(phase),
                (float) a, (float) (disc - discStep * (1 - partial)), (float) (cap - capStep * (1 - partial)));
    }

    /** White starts on the right (+X) and turns toward the window (+Z). Black stays opposite. */
    public record Frame(double x, double y, double z, float activity, float discTurn, float capTurn) {
        public float discRadius() {
            // Stay inside the 3x3x3 cavity and short of the other disc, regardless of disc tilt.
            return 0.63f - 0.19f * activity;
        }
    }
}
