package magicpointer;

import android.graphics.Bitmap;
import android.graphics.Rect;
import java.util.List;

/** A screenshot, for what apps and keyboards draw but do not report. Coordinates are 1920 x 1080. */
final class Picture {
    static final int W = 1920, H = 1080;
    private final int[] px;
    private final int w, h;

    Picture(Bitmap b) {
        w = b.getWidth();
        h = b.getHeight();
        px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        b.recycle();
    }

    int at(int x, int y) {
        int px1 = Math.max(0, Math.min(w - 1, x * w / W)), py1 = Math.max(0, Math.min(h - 1, y * h / H));
        return px[py1 * w + px1];
    }

    /** Brightness of the darkest colour channel: high only for white. */
    int white(int x, int y) {
        int c = at(x, y);
        return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255));
    }

    /** The one of [keys] drawn on white, as Gboard for TV marks the chosen key, or null. */
    Rect whiteKey(List<Rect> keys) {
        Rect best = null;
        int most = 0;
        for (Rect r : keys) {
            int n = 0;
            for (int i = 0; i < 4; i++) { // beside the label: near the four corners
                int x = i % 2 == 0 ? r.left + 14 : r.right - 14, y = i < 2 ? r.top + r.height() / 3 : r.bottom - r.height() / 4;
                if (white(x, y) > 215) n++;
            }
            if (n > most) { most = n; best = r; }
        }
        return most >= 3 ? best : null;
    }
}
