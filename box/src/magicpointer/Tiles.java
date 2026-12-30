package magicpointer;

/**
 * Finds the film tiles in a picture of Prime Video, which draws its screens itself and reports no
 * items. Its highlight is a thin white ring that stays at the left while the rows move under it, so
 * a tile's place says how many presses of Right and Down bring it into the ring.
 * Works on 1920 x 1080 pixels and has no Android parts, so it can be tested on a computer.
 */
final class Tiles {
    interface Pixels { int at(int x, int y); }

    static final int W = 1920, H = 1080;
    /** left, top, right, bottom of the tile in the ring; null while something else is highlighted, such as a button. */
    final int[] ring;
    private final int start; // where every row's first tile begins
    private final boolean search; // the search page: letters at the left, and the ring also moves sideways
    private final Pixels p;

    private Tiles(Pixels p, int[] ring, boolean search) {
        this.p = p;
        this.ring = ring;
        this.search = search;
        start = search ? 612 : ring == null ? 143 : ring[0];
    }

    /** The tiles of a picture. */
    static Tiles in(Pixels p, boolean search) {
        for (int x = 60; x < W - 200; x++) {
            for (int y = 60; y < H - 60; y += 40) {
                if (!line(p, x, y)) continue;
                int top = y, bottom = y;
                while (top > 0 && line(p, x, top - 1)) top--;
                while (bottom < H - 1 && line(p, x, bottom + 1)) bottom++;
                if (bottom - top < 90 || bottom - top > 700) continue;
                int mid = (top + bottom) / 2, q = (bottom - top) / 4;
                for (int r = x + 120; r < Math.min(W - 8, x + 900); r++) {
                    if (!line(p, r, mid) || !line(p, r, mid - q) || !line(p, r, mid + q)) continue;
                    // The corners are round, so the ring's top and bottom are looked for at its middle.
                    int c = (x + r) / 2, t = top - 40, b = bottom + 40;
                    while (t < top + 8 && !(flat(p, c, t) && flat(p, c - 60, t) && flat(p, c + 60, t))) t++;
                    while (b > bottom - 8 && !(flat(p, c, b) && flat(p, c - 60, b) && flat(p, c + 60, b))) b--;
                    if (t >= top + 8 || b <= bottom - 8) break;
                    return new Tiles(p, new int[] {x + 6, t + 6, r - 6, b - 5}, search);
                }
            }
        }
        return new Tiles(p, null, search);
    }

    /** A tile: where it is (it may reach past the screen's edge), and how many presses of Right (or Left) and Down away from the ring. */
    static final class Tile {
        final int[] box;
        final int right, down;
        Tile(int[] box, int right, int down) { this.box = box; this.right = right; this.down = down; }
    }

    /** The tile at x, y, or null. */
    Tile at(int x, int y) {
        if (ring == null) return loose(x, y);
        int top = ring[1], bottom = ring[3];
        for (int down = 0; down < 4; down++) {
            if (y < top) return null;
            if (y <= bottom) {
                int pitch = pitch(top, bottom, down == 0);
                if (pitch == 0) return null;
                return tile(x, top, bottom, pitch, down);
            }
            // The next row: free space, perhaps its title and free space, its tiles.
            int v = bottom + 14; // below the ring
            while (v < H && !blankLine(v)) v++;
            while (v < H && blankLine(v)) v++;
            int title = v;
            while (v < H && !blankLine(v) && v - title < 60) v++;
            if (v - title < 60) while (v < H && blankLine(v)) v++;
            else v = title;
            if (v >= H - 40) return null;
            top = v;
            while (v < H && !blankLine(v)) v++;
            bottom = v - 1;
            if (bottom - top < 40) return null;
        }
        return null;
    }

    private Tile tile(int x, int top, int bottom, int pitch, int down) {
        int k = Math.floorDiv(x - start, pitch), left = start + k * pitch, right = left + pitch - GAP;
        if (x > right || search && k < 0) return null;
        int at = search && ring != null ? Math.round((ring[0] - start) / (float) pitch) : 0;
        return new Tile(new int[] {left, top, right, bottom}, k - at, down);
    }

    /** How far down such a tile is: unknown, as nothing says where the highlight is. */
    static final int BELOW = -1;

    /** The tile at x, y on a page without the ring: its row is what lies between two free lines. */
    private Tile loose(int x, int y) {
        int top = y, bottom = y;
        while (top > 0 && !blankStart(top - 1)) top--;
        while (bottom < H - 1 && !blankStart(bottom + 1)) bottom++;
        if (blankStart(y) || top < (search ? 130 : 300) || bottom - top < 60 || bottom - top > 700) return null;
        int pitch = pitch(top, bottom, true);
        return pitch == 0 ? null : tile(x, top, bottom, pitch, BELOW);
    }

    /** The highlighted button or tab, which is solid white with dark text, or null. */
    int[] button() {
        for (int y = 30; y < H - 40; y += 6) {
            for (int x = 40; x < W - 120; x++) {
                if (!solid(p.at(x, y))) continue;
                int r = x;
                while (r < W - 1 && solid(p.at(r + 1, y))) r++;
                if (r - x >= 100 && r - x <= 800) {
                    int c = x + 14, top = y, bottom = y; // beside the text
                    while (top > 0 && solid(p.at(c, top - 1))) top--;
                    while (bottom < H - 1 && solid(p.at(c, bottom + 1))) bottom++;
                    if (bottom - top >= 36 && bottom - top <= 100 && solid(p.at(r - 14, (top + bottom) / 2))) return new int[] {x - 6, top, r + 6, bottom};
                }
                x = r;
            }
        }
        return null;
    }

    private static boolean solid(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return Math.min(r, Math.min(g, b)) >= 232 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 8;
    }

    static boolean in(int[] box, int x, int y) { return x >= box[0] && x <= box[2] && y >= box[1] && y <= box[3]; }

    /** Whether nothing is drawn at the start of a line; the big picture above only reaches the rest of it. */
    private boolean blankStart(int y) {
        for (int x = start; x < start + 370; x += 3) if (!ground(p.at(x, y))) return false;
        return true;
    }

    private static final int GAP = 32;

    /**
     * The distance between the tiles of a row, or 0. Free columns stand before most tiles; the big
     * picture above can reach into some of them.
     */
    private int pitch(int top, int bottom, boolean first) {
        // The big picture fades out in the upper part of the first row; a hint covers the lower part of the next one.
        int a = first ? top + (bottom - top) / 3 : top + 10, b = first ? bottom - 10 : Math.min(bottom - 10, top + 85);
        int from = 0; // a few distances in a row fit: the middle one is right
        for (int d = 150; d < 900; d++) {
            int n = 0, good = 0;
            for (int left = start + d; left < W - 10; left += d) {
                boolean free = freeColumn(left - 20, a, b) && freeColumn(left - 14, a, b) && freeColumn(left - 8, a, b);
                if (n == 0 && !free) break;
                n++;
                if (free) good++;
            }
            boolean fits = n > 0 && good > 0.7 * n;
            if (fits && from == 0) from = d;
            if (!fits && from != 0) return (from + d - 1) / 2;
        }
        return 0;
    }

    private boolean freeColumn(int x, int a, int b) {
        for (int y = a; y < b; y += 3) if (!ground(p.at(x, y))) return false;
        return true;
    }

    private boolean blankLine(int y) {
        for (int x = start; x < W - 120; x += 3) if (!ground(p.at(x, y))) return false;
        return true;
    }

    /** The page's dark blue. */
    private static boolean ground(int c) { return (c >> 16 & 255) <= 14 && (c >> 8 & 255) <= 18 && (c & 255) <= 32; }

    private static boolean bright(int c) { return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)) > 150; }

    /** Part of the ring's upright sides: thin and bright, with the page's colour on both sides. */
    private static boolean line(Pixels p, int x, int y) {
        return bright(p.at(x, y)) && ground(p.at(x - 5, y)) && ground(p.at(x + 4, y));
    }

    /** Part of the ring's top or bottom. */
    private static boolean flat(Pixels p, int x, int y) {
        return bright(p.at(x, y)) && (ground(p.at(x, y - 5)) || ground(p.at(x, y + 5))) && (ground(p.at(x, y - 4)) || ground(p.at(x, y + 4)));
    }

    private static final int NX = 24, NY = 8;

    /** What a tile looks like: the upper part, which also shows on rows cut off at the bottom. */
    static float[] look(Pixels p, int[] box) {
        float[] v = new float[NX * NY];
        for (int j = 0; j < NY; j++) {
            for (int i = 0; i < NX; i++) {
                int x = box[0] + 12 + (box[2] - box[0] - 24) * i / (NX - 1), y = box[1] + 10 + 80 * j / (NY - 1), s = 0;
                if (x < 0 || x >= W) { v[j * NX + i] = Float.NaN; continue; }
                for (int k = 0; k < 9; k++) {
                    int c = p.at(Math.max(0, Math.min(W - 1, x + (k % 3 - 1) * 2)), Math.min(H - 1, y + (k / 3 - 1) * 2));
                    s += (c >> 16 & 255) + 2 * (c >> 8 & 255) + (c & 255);
                }
                v[j * NX + i] = s;
            }
        }
        return v;
    }

    /** How alike two looks are, 1 at most; how bright they are does not matter, as Prime dims the lower rows. */
    static float alike(float[] a, float[] b) {
        double ma = 0, mb = 0, ab = 0, aa = 0, bb = 0;
        int n = 0;
        for (int i = 0; i < a.length; i++) if (!Float.isNaN(a[i] + b[i])) { ma += a[i]; mb += b[i]; n++; }
        if (n < 24) return 0; // hardly anything of it in sight
        ma /= n;
        mb /= n;
        for (int i = 0; i < a.length; i++) {
            if (Float.isNaN(a[i] + b[i])) continue;
            ab += (a[i] - ma) * (b[i] - mb);
            aa += (a[i] - ma) * (a[i] - ma);
            bb += (b[i] - mb) * (b[i] - mb);
        }
        return aa == 0 || bb == 0 ? 0 : (float) (ab / Math.sqrt(aa * bb));
    }

    /** What the tile in the ring looks like, or null. */
    float[] chosen() { return ring == null ? null : look(p, ring); }

    float[] look(Tile t) { return look(p, t.box); }

    /** The tile of the ring's row that looks like [look], or null when none clearly does. */
    Tile find(float[] look) {
        Tile best = null;
        float most = SAME;
        for (int x = 20; x < W; x += 60) {
            Tile t = at(x, (ring[1] + ring[3]) / 2);
            if (t == null) continue;
            float a = alike(look, look(t));
            if (a > most) { most = a; best = t; }
        }
        return best;
    }

    static final float SAME = 0.75f;
}
