package com.lumina.ae2_gvt.twinstar_machine.structure;

/** Bottom to top, north to south. C is the anchor, '.' is required air, '-' is outside. */
public final class TwinStarLayout {
    static final String[][] LAYERS = {
            {"-aaa-", "aaaaa", "aaKaa", "aaaaa", "-aCa-"},
            {"-ppp-", "a...a", "d.h.d", "a...a", "-ggg-"},
            {"RRRRR", "R...R", "c...c", "R...R", "-ggg-"},
            {"-ooo-", "b...b", "D.w.D", "b...b", "-ggg-"},
            {"-bbb-", "bbbbb", "bbKbb", "bbbbb", "-bbb-"}
    };

    private TwinStarLayout() {}

    public static char cell(int x, int y, int z) {
        return LAYERS[y][z].charAt(x);
    }

    /** World X/Z offsets from the cap. The down face reverses Z in the block model. */
    static int tile(int dx, int dz) {
        return Math.abs(dx) > 1 || Math.abs(dz) > 1 ? 5 : 5 + dx + 3 * dz;
    }
}
