package com.lumina.ae2_gvt.twinstar_machine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TwinStarOrbitTest {
    private static final double EPS = 1e-6;
    private final TwinStarOrbit orbit = new TwinStarOrbit(0);

    @Test
    void enteringRangeUsesTheAlreadyElapsedRunTime() {
        assertEquals(0, new TwinStarOrbit(-1).sample(1).activity(), EPS);
        assertEquals(0.5, new TwinStarOrbit(20).sample(1).activity(), EPS);
        assertEquals(1, new TwinStarOrbit(Long.MAX_VALUE).sample(1).activity(), EPS);
    }

    @Test
    void runningAndCoastingHaveDifferentDurations() {
        advance(20, true);
        check(0.5, 0.65);
        advance(20, true);
        check(1, 0.45);
        advance(40, false);
        check(0.5, 0.65);
        advance(40, false);
        check(0, 0.85);
    }

    @Test
    void shortRunsAndRestartsPreserveMomentum() {
        advance(5, true);
        float shortRun = orbit.sample(1).activity();
        assertTrue(shortRun > 0 && shortRun < 0.05);
        advance(4, false);
        assertTrue(orbit.sample(1).activity() < shortRun);
        advance(2, true);
        assertEquals(shortRun, orbit.sample(1).activity());
        advance(10, false);
        check(0, 0.85);
    }

    @Test
    void whiteStartsOnTheRightAndCrossesInFrontAtAQuarterTurn() {
        assertEquals(0.85, orbit.sample(1).x(), EPS);
        assertEquals(0, orbit.sample(1).z(), EPS);
        advance(75, false);
        assertEquals(0, orbit.sample(1).x(), EPS);
        assertEquals(0.85, orbit.sample(1).z(), EPS);
        advance(75, false);
        assertEquals(-0.85, orbit.sample(1).x(), EPS);
        assertEquals(0, orbit.sample(1).z(), EPS);
    }

    @Test
    void fullSpeedPersistsAcrossBatchesAndPhaseWraps() {
        advance(300, false);
        assertEquals(0.85, orbit.sample(1).x(), EPS);
        assertEquals(Math.TAU / 300, angularStep(false), EPS);
        double idleDisc = discStep(false);
        advance(40, true);
        var start = orbit.sample(1);
        for (int i = 0; i < 1000; i++) {
            assertEquals(Math.TAU / 20, angularStep(true), EPS);
            check(1, 0.45);
        }
        assertPosition(start, orbit.sample(1));
        assertEquals(idleDisc * 3, discStep(true), EPS);
    }

    @Test
    void interpolationIsContinuousAndDiscsFitAtEveryRadius() {
        for (int tick = 0; tick < 500; tick++) {
            var before = orbit.sample(1);
            orbit.tick(tick % 150 < 60);
            assertPosition(before, orbit.sample(0));
            assertEquals(before.activity(), orbit.sample(0).activity());
            for (int sub = 0; sub <= 8; sub++) {
                var frame = orbit.sample(sub / 8f);
                double radius = radius(frame);
                assertTrue(frame.discRadius() < radius);
                assertTrue(frame.discRadius() > 0.36);
                assertTrue(frame.discRadius() + radius < 1.5);
                assertEquals(0, frame.y(), EPS);
                assertEquals(0.85 - 0.40 * frame.activity(), Math.hypot(frame.x(), frame.z()), EPS);
            }
            assertEquals(orbit.sample(0.5f), orbit.sample(0.5f));
        }
    }

    private void advance(int ticks, boolean running) {
        for (int i = 0; i < ticks; i++) orbit.tick(running);
    }

    private double angularStep(boolean running) {
        var a = orbit.sample(1);
        orbit.tick(running);
        var b = orbit.sample(1);
        return Math.acos((a.x() * b.x() + a.y() * b.y() + a.z() * b.z()) / (radius(a) * radius(b)));
    }

    private double discStep(boolean running) {
        var a = orbit.sample(1);
        orbit.tick(running);
        return (orbit.sample(1).discTurn() - a.discTurn() + Math.TAU) % Math.TAU;
    }

    private static double radius(TwinStarOrbit.Frame f) {
        return Math.sqrt(f.x() * f.x() + f.y() * f.y() + f.z() * f.z());
    }

    private void check(double activity, double radius) {
        var frame = orbit.sample(1);
        assertEquals(activity, frame.activity(), EPS);
        assertEquals(radius, radius(frame), EPS);
    }

    private static void assertPosition(TwinStarOrbit.Frame a, TwinStarOrbit.Frame b) {
        assertEquals(a.x(), b.x(), EPS);
        assertEquals(a.y(), b.y(), EPS);
        assertEquals(a.z(), b.z(), EPS);
    }
}
