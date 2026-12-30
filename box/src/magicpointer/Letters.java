package magicpointer;

/**
 * The letters of Prime Video's search page, which it draws itself: six in a row, with space,
 * backspace and "Löschen" below. The chosen one is solid white. 1920 x 1080 pixels, no Android parts.
 */
final class Letters {
    static final int COLS = 6, ROWS = 7, SPACE = 42, BACK = 43, CLEAR = 44;
    private static final int LEFT = 144, TOP = 154, SIZE = 66;
    private final Tiles.Pixels p;

    private Letters(Tiles.Pixels p) { this.p = p; }

    /** The letters of a picture, or null when it does not show them. */
    static Letters in(Tiles.Pixels p) {
        for (int k = 0; k < 40; k++) {
            int[] b = box(k);
            boolean drawn = false;
            for (int y = b[1] + 14; y < b[3] - 12 && !drawn; y += 2)
                for (int x = b[0] + 18; x < b[2] - 16 && !drawn; x++) drawn = bright(p.at(x, y));
            if (!drawn) return null;
        }
        // Between the letters there is nothing, except where the white key is.
        int full = 0;
        for (int k = 0; k < 36; k++) {
            int[] b = box(k);
            for (int y = b[1] + 6; y < b[3]; y += 9) if (bright(p.at(b[0] + 6, y))) { full++; break; }
        }
        return full <= 1 ? new Letters(p) : null;
    }

    /** left, top, right, bottom of a key. Keys count from 0, row by row. */
    static int[] box(int k) {
        if (k >= SPACE) { int l = LEFT + (k - SPACE) * 2 * SIZE; return new int[] {l, TOP + ROWS * SIZE, l + 2 * SIZE, TOP + (ROWS + 1) * SIZE}; }
        int l = LEFT + k % COLS * SIZE, t = TOP + k / COLS * SIZE;
        return new int[] {l, t, l + SIZE, t + SIZE};
    }

    /** The key at x, y, or -1. */
    static int at(int x, int y) {
        for (int k = 0; k <= CLEAR; k++) {
            int[] b = box(k);
            if ((k < 40 || k >= SPACE) && x >= b[0] && x < b[2] && y >= b[1] && y < b[3]) return k;
        }
        return -1;
    }

    /** The highlighted key, or -1 when the highlight is somewhere else. */
    int chosen() {
        for (int k = 0; k <= CLEAR; k++) {
            if (k == 40 || k == 41) continue;
            int[] b = box(k);
            int cx = (b[0] + b[2]) / 2, cy = (b[1] + b[3]) / 2, dx = k == CLEAR ? 50 : 24, dy = k >= SPACE ? 18 : 24;
            if (white(p.at(cx - dx, cy - dy)) && white(p.at(cx + dx, cy - dy)) && white(p.at(cx - dx, cy + dy)) && white(p.at(cx + dx, cy + dy))) return k;
        }
        return -1;
    }

    static final int UP = 0, DOWN = 1, TOLEFT = 2, TORIGHT = 3;

    /**
     * The next straight move from one key to another: direction and number of steps, or null when
     * there. The last rows are shorter, so it goes sideways before going down, and up before sideways.
     */
    static int[] move(int from, int to) {
        if (from == to) return null;
        int fr = from >= SPACE ? ROWS : from / COLS, tr = to >= SPACE ? ROWS : to / COLS;
        if (fr == ROWS && tr == ROWS) return new int[] {to > from ? TORIGHT : TOLEFT, Math.abs(to - from)};
        if (fr == ROWS) return new int[] {UP, 1}; // where that ends is looked up again
        int fc = from % COLS, tc = tr == ROWS ? (to == SPACE ? 0 : 2) : to % COLS;
        if (tr < fr) return new int[] {UP, fr - tr};
        if (tc != fc) return new int[] {tc > fc ? TORIGHT : TOLEFT, Math.abs(tc - fc)};
        return new int[] {DOWN, tr - fr};
    }

    private static int low(int c) { return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)); }
    private static boolean white(int c) { return low(c) >= 225; }
    private static boolean bright(int c) { return low(c) > 90; }
}
