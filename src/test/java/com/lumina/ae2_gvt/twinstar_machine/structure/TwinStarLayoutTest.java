package com.lumina.ae2_gvt.twinstar_machine.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class TwinStarLayoutTest {
    @Test
    void onlyExteriorCutoutsAreIgnored() {
        Map<Character, Integer> counts = new HashMap<>();
        for (int y = 0; y < 5; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 5; x++) {
                    char cell = TwinStarLayout.cell(x, y, z);
                    counts.merge(cell, 1, Integer::sum);
                    if (x > 0 && x < 4 && y > 0 && y < 4 && z > 0 && z < 4) {
                        char expected = x == 2 && z == 2 && y != 2 ? (y == 1 ? 'h' : 'w') : '.';
                        assertEquals(expected, cell);
                    }
                }
            }
        }
        assertEquals(Map.ofEntries(Map.entry('a', 23), Map.entry('b', 24), Map.entry('d', 2),
                Map.entry('D', 2), Map.entry('R', 9), Map.entry('g', 9), Map.entry('o', 3),
                Map.entry('c', 2), Map.entry('K', 2), Map.entry('C', 1), Map.entry('p', 3),
                Map.entry('h', 1), Map.entry('w', 1), Map.entry('.', 25), Map.entry('-', 18)), counts);
    }

    @Test
    void frontWindowAndRearPortRowAreOnOppositeFaces() {
        assertEquals('C', TwinStarLayout.cell(2, 0, 4));
        for (int x = 1; x <= 3; x++) {
            assertEquals('p', TwinStarLayout.cell(x, 1, 0));
            for (int y = 1; y <= 3; y++) assertEquals('g', TwinStarLayout.cell(x, y, 4));
        }
    }

    @Test
    void capUsesEightTilesAndTheOuterEdgeOnlyUsesTrim() {
        int[][] expected = {{5, 5, 5, 5, 5}, {5, 1, 2, 3, 5}, {5, 4, 5, 6, 5},
                {5, 7, 8, 9, 5}, {5, 5, 5, 5, 5}};
        for (int z = 0; z < 5; z++)
            for (int x = 0; x < 5; x++)
                assertEquals(expected[z][x], TwinStarLayout.tile(x - 2, z - 2));
    }
}
