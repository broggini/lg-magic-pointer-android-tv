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
 * <li>The on-screen keyboard gets finger taps.</li>
 * <li>Browsers listed in mouse-apps.txt get a real mouse, so their own cursor follows.</li>
 * </ul>
 */
final class Pointer {
    private static final int WIDTH = 1920, HEIGHT = 1080;

    /** What OK is holding down. */
    private static final int NONE = 0, KEY = 1, TOUCH = 2, MOUSE = 3, ITEM = 4;
    private static final long LONG_CLICK_MS = 600;

    private final Input input;
    private final Screen screen;
    private final Map<String, String> buttons = new HashMap<>();
    private final Set<String> mouseApps = new HashSet<>();
    private int press = NONE;
    private long downTime;
    private AccessibilityNodeInfo item;
    private int x, y, downX, downY;

    Pointer(Input input, Screen screen, File dir) {
        this.input = input;
        this.screen = screen;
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

    synchronized void handle(String[] m) throws Exception {
        if (!m[0].equals("p")) input.stillUsed();
        switch (m[0]) {
            case "m": at(m); moved(); break;
            case "d": at(m); down(); break;
            case "u": at(m); release(); break;
            case "w": at(m); wheel(Float.parseFloat(m[3])); break;
            case "k": key(Integer.parseInt(m[1]), m[2].equals("1"), Integer.parseInt(m[3])); break;
            case "b": button(m[1]); break;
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
        if (press == MOUSE) input.mouse(MotionEvent.ACTION_MOVE, x, y, downTime, true, 0);
        else if (press == NONE && mouseApp()) input.mouse(MotionEvent.ACTION_HOVER_MOVE, x, y, SystemClock.uptimeMillis(), false, 0);
    }

    private void down() throws Exception {
        if (press != NONE) return;
        downTime = SystemClock.uptimeMillis();
        downX = x;
        downY = y;
        if (screen.keyboardAt(x, y)) {
            press = TOUCH;
            input.touch(MotionEvent.ACTION_DOWN, x, y, downTime);
        } else if (mouseApp()) {
            press = MOUSE;
            input.mouse(MotionEvent.ACTION_HOVER_EXIT, x, y, downTime, false, 0);
            input.mouse(MotionEvent.ACTION_DOWN, x, y, downTime, true, 0);
            input.mouse(MotionEvent.ACTION_BUTTON_PRESS, x, y, downTime, true, 0);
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
                default: break;
            }
        } catch (Exception e) {
            System.out.println("release: " + e);
        }
    }

    private void click() {
        boolean held = SystemClock.uptimeMillis() - downTime >= LONG_CLICK_MS;
        AccessibilityNodeInfo n = item;
        item = null;
        int action = held ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
        // An item that refuses is left alone: OK on the highlight instead could open something else.
        if (!n.performAction(action)) System.out.println("item refused the click: " + n.getContentDescription());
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
        input.key(code, down, repeat);
    }

    /** A colour button: "app:package/activity" opens that app, "key:code" presses that key. */
    private void button(String name) throws Exception {
        String what = buttons.getOrDefault(name, "");
        if (what.startsWith("key:")) {
            input.press(Integer.parseInt(what.substring(4).trim()));
        } else if (what.startsWith("app:")) {
            new ProcessBuilder("/system/bin/am", "start", "-a", "android.intent.action.MAIN", "-n", what.substring(4).trim())
                    .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
        }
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
