package com.lumina.ae2_gvt.twinstar_machine.recipe;

import java.util.Arrays;
import java.util.function.IntPredicate;

/** Integer-only batch calculations. No full-batch amount may wrap or be rounded down. */
public final class BatchMath {
    private BatchMath() {}

    public static int maximum(int bound, IntPredicate fits) {
        int low = 0;
        while (low < bound) {
            int mid = bound - (bound - low) / 2;
            if (fits.test(mid)) low = mid;
            else bound = mid - 1;
        }
        return low;
    }

    /** Bill the first remainder steps one extra FE each. Speed cards group steps without changing their cost. */
    public static long cost(long total, int time, int progress, int steps) {
        int count = Math.min(steps, time - progress);
        return total / time * count + Math.min(count, Math.max(0, total % time - progress));
    }

    /** Each row is a requirement, each column a slot. Reroute earlier matches when item tags overlap. */
    static long[] allocate(long[] available, long[] required, boolean[][] accepts, long runs) {
        int slots = available.length;
        long[][] used = new long[required.length][slots];
        long[] left = available.clone();
        boolean[] visited = new boolean[slots];
        for (int i = 0; i < required.length; i++) {
            if (runs <= 0 || required[i] <= 0 || required[i] > Long.MAX_VALUE / runs) return null;
            long need = required[i] * runs;
            while (need > 0) {
                Arrays.fill(visited, false);
                long moved = assign(i, need, left, accepts, used, visited);
                if (moved == 0) return null;
                need -= moved;
            }
        }
        for (int i = 0; i < slots; i++) left[i] = available[i] - left[i];
        return left;
    }

    private static long assign(int row, long need, long[] left, boolean[][] accepts, long[][] used, boolean[] visited) {
        for (int s = 0; s < left.length; s++) {
            if (!accepts[row][s] || visited[s]) continue;
            visited[s] = true;
            long moved = Math.min(need, left[s]);
            left[s] -= moved;
            if (moved == 0) {
                for (int other = 0; other < used.length; other++) {
                    if (other == row || used[other][s] == 0) continue;
                    moved = assign(other, Math.min(need, used[other][s]), left, accepts, used, visited);
                    if (moved > 0) {
                        used[other][s] -= moved;
                        break;
                    }
                }
            }
            if (moved > 0) {
                used[row][s] += moved;
                return moved;
            }
        }
        return 0;
    }
}
