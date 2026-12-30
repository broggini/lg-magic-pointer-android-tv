package magicpointer;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the remote does on the box, the way the TV's own home screen behaves:
 * <ul>
 * <li>Moving the remote only moves the cursor (drawn by the TV); nothing on the box moves.</li>
 * <li>OK while the cursor is shown clicks what it is on, through accessibility: the item opens
 * without the highlight or the page moving. Held for 0.6 s it is a long click (the app's menu).</li>
 * <li>The arrows, the wheel and OK after an arrow (cursor hidden) work the highlight, as on any remote.</li>
 * <li>A click beside every item does nothing.</li>
 * <li>Apps that draw everything themselves (Netflix, Prime Video) name no items: there OK presses OK,
 * as it does while an app shows something it does not report (Lounge's tile menu).</li>
 * <li>The keys of the on-screen keyboard are clicked like any item; a keyboard that does not name them gets finger taps.</li>
 * <li>While the cursor moves, the TV app is told which item a click would open, to frame it.</li>
 * <li>Browsers listed in mouse-apps.txt get a real mouse, so their own cursor follows.</li>
 * </ul>
 */
final class Pointer {
    private static final int WIDTH = 1920, HEIGHT = 1080;

    /** What OK is holding down. */
    private static final int NONE = 0, KEY = 1, TOUCH = 2, MOUSE = 3, ITEM = 4, LETTER = 5, TILE = 6, DRAWN = 7, BLIND = 8;
    private static final long LONG_CLICK_MS = 600;

    private final Input input;
    private final Screen screen;
    private final Map<String, String> buttons = new HashMap<>();
    private final Set<String> mouseApps = new HashSet<>();
    private int press = NONE;
    private long downTime;
    private AccessibilityNodeInfo item;
    private int x, y, downX, downY;

    /** Sends a message back to the TV app. */
    interface Reply { void send(String text) throws IOException; }

    Pointer(Input input, Screen screen, File dir) {
        this.input = input;
        this.screen = screen;
        Thread t = new Thread(this::hover, "hover");
        t.setDaemon(true);
        t.start();
        buttons.put("red", "");
        buttons.put("green", "");
        buttons.put("yellow", "key:" + KeyEvent.KEYCODE_PROG_YELLOW);
        buttons.put("blue", "key:" + KeyEvent.KEYCODE_HOME);
        read(new File(dir, "buttons.txt"), l -> {
            int eq = l.indexOf('=');
            if (eq > 0) buttons.put(l.substring(0, eq).trim().toLowerCase(Locale.ROOT), l.substring(eq + 1).trim());
        });
        mouseApps.add("com.internet.tvbrowser");
        read(new File(dir, "mouse-apps.txt"), mouseApps::add);
    }

    synchronized void handle(String[] m, Reply reply) throws Exception {
        if (!m[0].equals("p")) input.stillUsed();
        switch (m[0]) {
            case "m": at(m); moved(); askHover(reply); break;
            case "d": at(m); down(); break;
            case "u": at(m); release(); break;
            case "w": at(m); wheel(Float.parseFloat(m[3])); break;
            case "k": key(Integer.parseInt(m[1]), m[2].equals("1"), Integer.parseInt(m[3])); break;
            case "b": button(m[1].toLowerCase(Locale.ROOT)); break;
            case "a": button(LEGACY.getOrDefault(m[1], "")); break;
            case "v": log(m); break;
            case "l": screen.list(); break;
            default: break;
        }
    }

    /** TV app 0.3.0 named the colour buttons by the apps they first opened. */
    private static final Map<String, String> LEGACY = Map.of("netflix", "red", "disney", "green", "ard", "yellow", "prime", "blue");

    private static void log(String[] m) {
        String s = String.join(" ", m);
        System.out.println("tv:" + s.substring(1, Math.min(s.length(), 300)));
    }

    private void at(String[] m) {
        x = Math.round(clamp(Float.parseFloat(m[1])) * (WIDTH - 1));
        y = Math.round(clamp(Float.parseFloat(m[2])) * (HEIGHT - 1));
    }

    private void moved() throws Exception {
        if (Math.abs(x - keyX) + Math.abs(y - keyY) > 30) moved = true;
        if (press == MOUSE) input.mouse(MotionEvent.ACTION_MOVE, x, y, downTime, true, 0);
        else if (press == NONE && mouseApp()) input.mouse(MotionEvent.ACTION_HOVER_MOVE, x, y, SystemClock.uptimeMillis(), false, 0);
    }

    private void down() throws Exception {
        if (press != NONE) return;
        downTime = SystemClock.uptimeMillis();
        downX = x;
        downY = y;
        if (screen.keyboardAt(x, y)) {
            item = screen.keyAt(x, y);
            if (item != null) {
                press = LETTER;
            } else { // a keyboard that does not name its keys
                press = TOUCH;
                input.touch(MotionEvent.ACTION_DOWN, x, y, downTime);
            }
        } else if (moved && NETFLIX.equals(screen.app()) && netflixKey(x, y) >= 0) {
            press = BLIND;
            letter = netflixKey(x, y);
        } else if (mouseApp()) {
            press = MOUSE;
            input.mouse(MotionEvent.ACTION_HOVER_EXIT, x, y, downTime, false, 0);
            input.mouse(MotionEvent.ACTION_DOWN, x, y, downTime, true, 0);
            input.mouse(MotionEvent.ACTION_BUTTON_PRESS, x, y, downTime, true, 0);
        } else if (drawnApp() && look(0) != null && letters != null && Letters.at(x, y) >= 0) {
            press = DRAWN;
            letter = Letters.at(x, y);
        } else if (drawnApp() && tiles != null) {
            tile = tiles.at(x, y);
            if (tile != null) {
                press = TILE;
                tileLook = tiles.look(tile);
            } else if (tiles.ring == null) {
                // OK is for the highlighted button, so only on it; without one (a film is playing) anywhere.
                int[] b = tiles.button();
                if (b == null || Tiles.in(b, x, y)) {
                    press = KEY;
                    input.key(KeyEvent.KEYCODE_DPAD_CENTER, true, 0);
                }
            } // else beside every tile: nothing, as elsewhere
        } else {
            Screen.Target target = screen.target(x, y, (long) WIDTH * HEIGHT);
            // Right after a change the app may briefly report no highlight: look again before guessing.
            for (int i = 0; i < 3 && target.kind == Screen.Target.UNSURE; i++) {
                Thread.sleep(100);
                target = screen.target(x, y, (long) WIDTH * HEIGHT);
            }
            if (target.kind == Screen.Target.ITEM) {
                press = ITEM; // clicked when OK is let go, to tell a click from a long click
                item = target.item;
            } else if (target.kind != Screen.Target.NOTHING) {
                press = KEY;
                input.key(KeyEvent.KEYCODE_DPAD_CENTER, true, 0);
            }
        }
    }

    /** Lets go of OK; also called when the TV app goes away in the middle of a press. */
    synchronized void release() {
        int was = press;
        press = NONE;
        try {
            switch (was) {
                // The finger lifts where it went down: a hand that shakes while pressing must not make the tap a swipe.
                case TOUCH: input.touch(MotionEvent.ACTION_UP, downX, downY, downTime); break;
                case MOUSE:
                    input.mouse(MotionEvent.ACTION_BUTTON_RELEASE, x, y, downTime, false, 0);
                    input.mouse(MotionEvent.ACTION_UP, x, y, downTime, false, 0);
                    break;
                case KEY: input.key(KeyEvent.KEYCODE_DPAD_CENTER, false, 0); break;
                case ITEM: click(); break;
                case LETTER: type(); break;
                case DRAWN: letter(letter); break;
                case BLIND: {
                    char c = NETFLIX_KEYS.charAt(letter);
                    if (c == '<') input.press(KeyEvent.KEYCODE_DEL);
                    else if (c == ' ') input.press(KeyEvent.KEYCODE_SPACE);
                    else input.text(String.valueOf(c));
                    typing = true;
                    break;
                }
                case TILE: {
                    Tiles.Tile t = tile;
                    float[] l = tileLook;
                    boolean held = SystemClock.uptimeMillis() - downTime >= LONG_CLICK_MS;
                    walk(() -> toTile(t, l, held));
                    break;
                }
                default: break;
            }
        } catch (Exception e) {
            System.out.println("release: " + e);
        }
    }

    /**
     * Netflix neither reports its search letters nor lets its picture be read, but it takes
     * letters from a keyboard, and its letters always stand in the same place. Whether its search
     * is open is not known: elsewhere in Netflix a letter does nothing. So a click there types
     * only when the pointer was moved to it; after an arrow press OK is for the highlight.
     */
    private static final String NETFLIX = "com.netflix.ninja", NETFLIX_KEYS = " <abcdefghijklmnopqrstuvwxyz1234567890";
    private static final int NX = 70, NY = 130, NW = 66, NH = 64;
    private volatile boolean moved = true, typing; // typing: a letter was clicked, so the search is open
    private int keyX, keyY;

    /** Place in NETFLIX_KEYS of the key at x, y, or -1. */
    private static int netflixKey(int x, int y) {
        int c = Math.floorDiv(x - NX, NW), r = Math.floorDiv(y - NY, NH);
        if (c < 0 || c > 5 || r < 0 || r > 6) return -1;
        return r == 0 ? c / 3 : 2 + (r - 1) * 6 + c;
    }

    private static String netflixFrame(int k) {
        int c = k < 2 ? k * 3 : (k - 2) % 6, r = k < 2 ? 0 : 1 + (k - 2) / 6, w = k < 2 ? 3 : 1;
        return frame(NX + c * NW, NY + r * NH, NX + (c + w) * NW, NY + (r + 1) * NH);
    }

    private static final Set<String> FOCUS_FIRST = Set.of("com.disney.disneyplus");

    private void click() {
        boolean held = SystemClock.uptimeMillis() - downTime >= LONG_CLICK_MS;
        AccessibilityNodeInfo n = item;
        item = null;
        int action = held ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
        // Disney+ takes a click on its menu for a step down the page, and ARD's letters take no
        // clicks at all: these need the highlight there and OK.
        if (!held && (FOCUS_FIRST.contains(screen.app()) || !n.isClickable())) {
            n.refresh();
            boolean there = n.isFocused();
            if (!there) {
                n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                // It has to stay there: ARD gives the highlight back to the film it came from.
                for (int i = 0, seen = 0; i < 12 && !there; i++) {
                    SystemClock.sleep(40);
                    seen = n.refresh() && n.isFocused() ? seen + 1 : 0;
                    if (seen == 0 && i % 4 == 3) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    there = seen >= 3;
                }
            }
            if (!there && !n.isClickable()) { System.out.println("no highlight on: " + n.getText()); return; }
            if (there) {
                try { input.press(KeyEvent.KEYCODE_DPAD_CENTER); } catch (Exception e) { System.out.println("ok: " + e); }
                return;
            }
        }
        // An item that refuses is left alone: OK on the highlight instead could open something else.
        if (!n.performAction(action)) System.out.println("item refused the click: " + n.getContentDescription());
    }

    /**
     * Types the key under the cursor. Gboard for TV ignores taps, and a click on any of its keys
     * types the highlighted one. So a letter goes in as a key press of its own; the other keys
     * (Shift, symbols, Done, suggestions) get the highlight first.
     */
    private void type() throws Exception {
        AccessibilityNodeInfo n = item;
        item = null;
        CharSequence d = n.getContentDescription() != null ? n.getContentDescription() : n.getText();
        String label = d == null ? "" : d.toString();
        if (label.equals("Space") || label.equals("Leerzeichen")) { input.press(KeyEvent.KEYCODE_SPACE); return; }
        if (label.equals("Delete") || label.equals("Löschen")) { input.press(KeyEvent.KEYCODE_DEL); return; }
        if (label.codePointCount(0, label.length()) == 1 && input.text(label)) return;
        android.graphics.Rect to = new android.graphics.Rect();
        n.getBoundsInScreen(to);
        walk(() -> toKey(to));
    }

    /** Moves the keyboard's highlight to the key at [to], checking the picture after every step, then presses it. */
    private void toKey(android.graphics.Rect to) throws Exception {
        String before = "";
        for (int step = 0; step < 24; step++) {
            Picture p = screen.picture();
            android.graphics.Rect at = p == null ? null : p.whiteKey(screen.keys());
            if (at == null) { System.out.println("keyboard: no highlight seen"); return; }
            if (at.contains(to.centerX(), to.centerY())) { input.press(KeyEvent.KEYCODE_DPAD_CENTER); return; }
            int code;
            if (to.centerY() > at.bottom) code = KeyEvent.KEYCODE_DPAD_DOWN;
            else if (to.centerY() < at.top) code = KeyEvent.KEYCODE_DPAD_UP;
            else code = to.centerX() > at.centerX() ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            String now = at.toShortString() + code;
            if (now.equals(before)) { System.out.println("keyboard: highlight stuck at " + at.toShortString()); return; }
            before = now;
            input.press(code);
            Thread.sleep(90);
        }
    }

    /** Prime Video draws its tiles itself; they are found in the picture. (Netflix does not let its picture be read.) */
    private static final String PRIME = "com.amazon.amazonvideo.livingroom";
    private volatile Tiles tiles;
    private volatile long tilesAt;
    private Tiles.Tile tile;
    private float[] tileLook;

    private boolean drawnApp() { return PRIME.equals(screen.app()); }

    /** The tiles on screen, from a picture at most [age] ms old; null when there are none. */
    private Tiles look(long age) {
        synchronized (lookLock) { // so an older picture never replaces a newer one
            long now = SystemClock.uptimeMillis();
            if (now - tilesAt > age) {
                Picture p = screen.picture();
                letters = p == null ? null : Letters.in(p::at);
                tiles = p == null ? null : Tiles.in(p::at, letters != null);
                tilesAt = now;
            }
            return tiles;
        }
    }

    /** Waits until the ring rests on a tile and the row has stopped moving; null when that does not happen. */
    private Tiles settled() throws InterruptedException {
        float[] before = null;
        for (int i = 0; i < 14; i++) {
            Thread.sleep(110);
            Tiles t = look(0);
            float[] now = t == null ? null : t.chosen();
            if (now != null && before != null && Tiles.alike(before, now) > 0.985f) return t;
            before = now;
        }
        return null;
    }

    /**
     * Brings the clicked tile into Prime Video's ring and opens it. It is opened only when the
     * tile in the ring looks like the one that was clicked.
     */
    private void toTile(Tiles.Tile t, float[] look, boolean held) throws Exception {
        int right = t.right;
        if (t.down == Tiles.BELOW) { // from a button or menu: go down until the tile's row has the ring
            Tiles.Tile at = null;
            for (int i = 0; i < 7 && letters != null && letters.chosen() >= 0; i++) { // from the letters to what was found
                steps(KeyEvent.KEYCODE_DPAD_RIGHT, 1);
                Thread.sleep(120);
                look(0);
            }
            for (int i = 0; i < 4 && at == null; i++) {
                if (i > 0 || look(0) == null || tiles.ring == null) steps(KeyEvent.KEYCODE_DPAD_DOWN, 1);
                Tiles s = settled();
                at = s == null ? null : s.find(look);
            }
            if (at == null) { System.out.println("row not reached, nothing opened"); return; }
            right = at.right;
        } else {
            steps(KeyEvent.KEYCODE_DPAD_DOWN, t.down);
        }
        for (int round = 0; round < 4; round++) {
            if (t.down > 0 && round == 0) { // the row keeps its own place: look where the tile is now
                Tiles s = settled();
                Tiles.Tile at = s == null ? null : s.find(look);
                if (at != null) right = at.right;
            }
            steps(right > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT, Math.abs(right));
            Tiles s = settled();
            if (s == null) break;
            if (Tiles.alike(look, s.chosen()) > Tiles.SAME) {
                if (!drawnApp()) return;
                input.key(KeyEvent.KEYCODE_DPAD_CENTER, true, 0);
                if (held) { Thread.sleep(700); input.key(KeyEvent.KEYCODE_DPAD_CENTER, true, 1); }
                input.key(KeyEvent.KEYCODE_DPAD_CENTER, false, 0);
                return;
            }
            Tiles.Tile at = s.find(look);
            if (at == null || at.right == 0) break;
            right = at.right;
        }
        System.out.println("tile not reached, nothing opened");
    }

    private final Object lookLock = new Object();
    private volatile Letters letters;
    private int letter;
    /** Letters clicked but not typed yet: clicking is faster than the highlight. */
    private final java.util.ArrayDeque<Integer> waiting = new java.util.ArrayDeque<>();
    private Thread typist;

    private void letter(int k) {
        synchronized (waiting) {
            if (typist != null && typist == walking && typist.isAlive() && !typist.isInterrupted() && !waiting.isEmpty()) { waiting.add(k); return; }
        }
        stopWalk();
        synchronized (waiting) { waiting.clear(); waiting.add(k); }
        walk(() -> {
            for (;;) {
                int next;
                synchronized (waiting) { if (waiting.isEmpty()) return; next = waiting.peek(); }
                if (!toLetter(next)) { synchronized (waiting) { waiting.clear(); } return; }
                synchronized (waiting) { if (Thread.interrupted()) return; waiting.poll(); if (waiting.isEmpty()) return; }
            }
        });
        typist = walking;
    }

    private static final int[] ARROWS = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT};

    /** Moves Prime Video's highlight to a letter and presses it, once the picture shows it there. */
    private boolean toLetter(int k) throws Exception {
        int left = 0;
        for (int round = 0; round < 10; round++) {
            int at = -1;
            for (int i = 0, before = -2; i < 8; i++) { // until it rests
                look(0);
                Letters l = letters;
                if (l == null) { System.out.println("letters gone"); return false; }
                at = l.chosen();
                if (at == before && (at >= 0 || i >= 4)) break;
                before = at;
                Thread.sleep(50);
            }
            if (at < 0) { // on a film found: the letters are to the left of it
                if (++left > 3) break;
                steps(KeyEvent.KEYCODE_DPAD_LEFT, 1);
                continue;
            }
            int[] m = Letters.move(at, k);
            if (m == null) {
                if (!drawnApp()) return false;
                input.press(KeyEvent.KEYCODE_DPAD_CENTER);
                Thread.sleep(60);
                return true;
            }
            for (int i = 0; i < m[1]; i++) {
                if (!drawnApp()) return false;
                input.press(ARROWS[m[0]]);
                Thread.sleep(70);
            }
            Thread.sleep(60);
        }
        System.out.println("letter " + k + " not reached");
        return false;
    }

    private void steps(int code, int n) throws Exception {
        for (int i = 0; i < n; i++) {
            if (!drawnApp()) throw new InterruptedException();
            input.press(code);
            Thread.sleep(140);
        }
    }

    private interface Walk { void go() throws Exception; }

    private Thread walking;

    /** Runs a walk of the highlight beside the input; a new one ends the one before. */
    private void walk(Walk w) {
        stopWalk();
        walking = new Thread(() -> {
            try {
                w.go();
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                System.out.println("walk: " + e);
            }
        }, "walk");
        walking.setDaemon(true);
        walking.start();
    }

    private void stopWalk() {
        if (walking != null) walking.interrupt();
    }

    /*
     * The item under the cursor, looked up beside the input so that moving stays smooth: at most
     * every 70 ms, and only sent when it changed.
     */
    private final Object hoverLock = new Object();
    private Reply hoverReply, sentTo;
    private int hoverX, hoverY;
    private boolean hoverWanted;
    private String sent = "";

    private void askHover(Reply reply) {
        synchronized (hoverLock) {
            hoverX = x;
            hoverY = y;
            hoverReply = reply;
            hoverWanted = true;
            hoverLock.notifyAll();
        }
    }

    private static String frame(int left, int top, int right, int bottom) {
        return String.format(Locale.ROOT, "h %.4f %.4f %.4f %.4f", Math.max(0, left) / (float) WIDTH, top / (float) HEIGHT,
                Math.min(WIDTH, right) / (float) WIDTH, Math.min(HEIGHT, bottom) / (float) HEIGHT);
    }

    private void hover() {
        while (true) {
            int px, py;
            Reply reply;
            try {
                synchronized (hoverLock) {
                    while (!hoverWanted) hoverLock.wait();
                    hoverWanted = false;
                    px = hoverX;
                    py = hoverY;
                    reply = hoverReply;
                }
                String text = "h";
                AccessibilityNodeInfo hit = null;
                if (screen.keyboardAt(px, py)) {
                    hit = screen.keyAt(px, py);
                } else if (typing && NETFLIX.equals(screen.app())) {
                    int k = netflixKey(px, py);
                    if (k >= 0) text = netflixFrame(k);
                } else if (drawnApp()) {
                    Tiles s = look(400);
                    int key = s != null && letters != null ? Letters.at(px, py) : -1;
                    Tiles.Tile t = s == null || key >= 0 ? null : s.at(px, py);
                    int[] box = key >= 0 ? Letters.box(key) : t != null ? t.box : s != null && s.ring == null ? s.button() : null;
                    if (box != null && (key >= 0 || t != null || Tiles.in(box, px, py))) text = frame(box[0], box[1], box[2], box[3]);
                } else if (!mouseApp()) {
                    Screen.Target target = screen.target(px, py, (long) WIDTH * HEIGHT);
                    if (target.kind == Screen.Target.ITEM) hit = target.item;
                }
                if (hit != null) {
                    android.graphics.Rect r = new android.graphics.Rect();
                    hit.getBoundsInScreen(r);
                    text = frame(r.left, r.top, r.right, r.bottom);
                }
                if (reply != sentTo || !text.equals(sent)) {
                    reply.send(text);
                    sent = text;
                    sentTo = reply;
                }
                Thread.sleep(70);
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                sentTo = null; // the TV app has gone; the next one gets a fresh answer
            }
        }
    }

    private void wheel(float ticks) throws Exception {
        if (mouseApp()) {
            input.mouse(MotionEvent.ACTION_SCROLL, x, y, SystemClock.uptimeMillis(), false, ticks);
            return;
        }
        int code = ticks > 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
        for (int i = 0; i < Math.min(Math.round(Math.abs(ticks)), 5); i++) input.press(code);
    }

    private void key(int code, boolean down, int repeat) throws Exception {
        if (code <= 0 || code > KeyEvent.getMaxKeyCode()) return;
        if (down) {
            stopWalk();
            moved = typing = false;
            keyX = x;
            keyY = y;
        }
        input.key(code, down, repeat);
    }

    /**
     * A colour button runs its steps from buttons.txt, separated by commas:
     * "app:package/activity" opens an app, "key:code" presses a key, "wait:ms" waits, and
     * "click:label" clicks the item whose label starts so (scrolling to it if need be).
     * Runs beside the input, so the remote stays usable meanwhile.
     */
    private void button(String name) {
        String steps = buttons.getOrDefault(name, "");
        if (steps.isEmpty()) return;
        Thread t = new Thread(() -> {
            for (String step : steps.split(",")) {
                step = step.trim();
                try {
                    if (step.startsWith("key:")) {
                        input.press(Integer.parseInt(step.substring(4).trim()));
                    } else if (step.startsWith("app:")) {
                        new ProcessBuilder("/system/bin/am", "start", "-a", "android.intent.action.MAIN", "-n", step.substring(4).trim())
                                .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
                    } else if (step.startsWith("wait:")) {
                        Thread.sleep(Math.min(Long.parseLong(step.substring(5).trim()), 5000));
                    } else if (step.startsWith("click:")) {
                        if (!screen.clickLabel(step.substring(6).trim(), this::down1)) { System.out.println(name + ": not found: " + step); return; }
                    }
                } catch (Exception e) {
                    System.out.println(name + ": " + step + ": " + e);
                    return;
                }
            }
        }, "button");
        t.setDaemon(true);
        t.start();
    }

    private void down1() {
        try { input.press(KeyEvent.KEYCODE_DPAD_DOWN); } catch (Exception e) { System.out.println("down: " + e); }
    }

    private boolean mouseApp() {
        return mouseApps.contains(screen.app());
    }

    private static float clamp(float v) {
        return v >= 0 ? Math.min(v, 1) : 0; // also turns NaN into 0
    }

    private interface Line { void take(String line); }

    private static void read(File f, Line out) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String l; (l = r.readLine()) != null; ) {
                l = l.trim();
                if (!l.isEmpty() && !l.startsWith("#")) out.take(l);
            }
        } catch (IOException e) {
            System.out.println("no " + f.getName() + ", using defaults");
        }
    }
}
