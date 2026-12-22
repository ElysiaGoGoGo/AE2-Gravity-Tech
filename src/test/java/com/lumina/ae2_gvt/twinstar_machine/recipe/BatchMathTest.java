package com.lumina.ae2_gvt.twinstar_machine.recipe;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BatchMathTest {
    @Test
    void reallocatesOverlappingTagsToLeaveExactItemsAvailable() {
        boolean[][] accepts = {{true, true, false}, {false, true, true}, {true, false, false}};
        long[] stock = {2, 2, 2};
        assertArrayEquals(new long[]{2, 2, 2}, BatchMath.allocate(stock, new long[]{1, 1, 1}, accepts, 2));
        assertArrayEquals(new long[]{2, 2, 2}, stock);
    }

    @Test
    void canSplitAcrossSlotsButCannotUseTheSameUnitsTwice() {
        boolean[][] accepts = {{true, true, false}, {true, true, false}};
        assertArrayEquals(new long[]{4, 6, 0}, BatchMath.allocate(new long[]{4, 6, 20}, new long[]{3, 2}, accepts, 2));
        assertNull(BatchMath.allocate(new long[]{4, 5, 20}, new long[]{3, 2}, accepts, 2));
    }

    @Test
    void rejectsOverflowBeforeMatching() {
        boolean[][] accepts = {{true}};
        assertNull(BatchMath.allocate(new long[]{Long.MAX_VALUE}, new long[]{Long.MAX_VALUE / 2 + 1}, accepts, 2));
        assertNull(BatchMath.allocate(new long[]{Long.MAX_VALUE}, new long[]{1}, accepts, 0));
        assertArrayEquals(new long[]{Long.MAX_VALUE}, BatchMath.allocate(new long[]{Long.MAX_VALUE}, new long[]{1}, accepts, Long.MAX_VALUE));
    }

    @Test
    void findsLargestFeasibleBatchIncludingBoundaries() {
        assertEquals(0, BatchMath.maximum(256, n -> false));
        assertEquals(13, BatchMath.maximum(256, n -> n <= 13));
        assertEquals(256, BatchMath.maximum(256, n -> true));
        assertEquals(Integer.MAX_VALUE, BatchMath.maximum(Integer.MAX_VALUE, n -> true));
        assertEquals(0, BatchMath.maximum(0, n -> fail("zero bound must not be probed")));
    }

    @Test
    void speedChangesAndShortLastTicksPreserveTheExactEnergyBill() {
        assertEquals(81, BatchMath.cost(404, 5, 0, 1));
        assertEquals(323, BatchMath.cost(404, 5, 1, 5));
        for (long total : new long[]{1, 7, 100, 101, Long.MAX_VALUE}) {
            for (int time = 1; time < 100; time++) {
                long paid = 0;
                for (int progress = 0; progress < time;) {
                    int speed = 1 + (progress % 5);
                    paid = Math.addExact(paid, BatchMath.cost(total, time, progress, speed));
                    progress += speed;
                }
                assertEquals(total, paid);
            }
        }
    }
}
