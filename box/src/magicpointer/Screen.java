package magicpointer;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/** What is on the box's screen, read through UiAutomation as the shell user may. */
final class Screen {
    private final UiAutomation ui;

    Screen() throws Exception {
        HandlerThread t = new HandlerThread("ui");
        t.start();
        Object link = Class.forName("android.app.UiAutomationConnection").getConstructor().newInstance();
        ui = UiAutomation.class.getConstructor(Looper.class, Class.forName("android.app.IUiAutomationConnection"))
                .newInstance(t.getLooper(), link);
        // Leaves the accessibility services that are on running, such as a launcher's remote buttons.
        UiAutomation.class.getMethod("connect", int.class).invoke(ui, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        AccessibilityServiceInfo info = ui.getServiceInfo();
        info.eventTypes = 0;
        info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        ui.setServiceInfo(info);
    }

    /**
     * Forgets what was read before. Without accessibility events (none are asked for, to keep the
     * box quiet) the cached tree is never refreshed and would show a screen that has long changed.
     */
    private void fresh() {
        try {
            UiAutomation.class.getMethod("clearCache").invoke(ui); // Android 14 and later
        } catch (ReflectiveOperationException e) {
            AccessibilityServiceInfo info = ui.getServiceInfo(); // older: setting the info clears the cache too
            ui.setServiceInfo(info);
        }
    }

    private String app = "";
    private long appAt;

    /** The package of the app in front, or "" when it cannot be read. Looked up at most twice a second. */
    synchronized String app() {
        long now = SystemClock.uptimeMillis();
        if (now - appAt < 500) return app;
        appAt = now;
        try {
            fresh();
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            CharSequence p = root == null ? null : root.getPackageName();
            app = p == null ? "" : p.toString();
        } catch (RuntimeException e) {
            app = "";
        }
        return app;
    }

    /** Whether the on-screen keyboard is shown and covers x, y. */
    synchronized boolean keyboardAt(int x, int y) {
        try {
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                Rect r = new Rect();
                w.getBoundsInScreen(r);
                if (r.contains(x, y)) return true;
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    /** The key of the on-screen keyboard under x, y, or null. Gboard for TV ignores taps but takes clicks on its keys. */
    synchronized AccessibilityNodeInfo keyAt(int x, int y) {
        try {
            fresh();
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                AccessibilityNodeInfo root = w.getRoot();
                AccessibilityNodeInfo hit = root == null ? null : find(root, x, y, 1920L * 1080 / 5, 0);
                if (hit != null) return hit;
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    /** Every key and word suggestion of the on-screen keyboard. */
    synchronized java.util.List<Rect> keys() {
        java.util.List<Rect> out = new java.util.ArrayList<>();
        try {
            fresh();
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD && w.getRoot() != null) keys(w.getRoot(), out, 0);
            }
        } catch (RuntimeException ignored) { }
        return out;
    }

    private static void keys(AccessibilityNodeInfo n, java.util.List<Rect> out, int depth) {
        if (depth > 60) return;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (n.isVisibleToUser() && n.isClickable() && !r.isEmpty() && r.width() < 900) out.add(r);
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) keys(c, out, depth + 1);
        }
    }

    /** The picture on screen now, or null. */
    Picture picture() {
        try {
            android.graphics.Bitmap b = ui.takeScreenshot();
            if (b == null) return null;
            if (b.getConfig() == android.graphics.Bitmap.Config.HARDWARE) b = b.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
            return new Picture(b);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** What a click at a point should do. */
    static final class Target {
        static final int ITEM = 0, NOTHING = 1, PRESS_OK = 2, UNSURE = 3;
        final int kind;
        final AccessibilityNodeInfo item;

        Target(int kind, AccessibilityNodeInfo item) { this.kind = kind; this.item = item; }
    }

    /**
     * ITEM: the smallest clickable item the app reports under x, y. NOTHING: the app reports its
     * items but none is there. PRESS_OK: the app draws its screen itself (Netflix, Prime Video
     * report one surface over everything), so OK has to act on its highlight. UNSURE: the app
     * reports no highlighted item, as while Lounge's tile menu (which it does not report) is open
     * or while a list is rebuilt: a click could reach something hidden under the menu.
     */
    synchronized Target target(int x, int y, long screenArea) {
        try {
            fresh();
            AccessibilityNodeInfo root = topAt(x, y);
            if (root == null || root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) == null) return new Target(Target.UNSURE, null);
            long tooBig = screenArea * 7 / 10;
            AccessibilityNodeInfo hit = find(root, x, y, tooBig, 0);
            if (hit != null) return new Target(Target.ITEM, hit);
            return new Target(count(root, tooBig, 0) >= 2 ? Target.NOTHING : Target.PRESS_OK, null);
        } catch (RuntimeException e) {
            return new Target(Target.UNSURE, null);
        }
    }

    private static int count(AccessibilityNodeInfo n, long tooBig, int depth) {
        if (depth > 60) return 0;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        int found = n.isVisibleToUser() && n.isEnabled() && n.isClickable() && !r.isEmpty() && (long) r.width() * r.height() < tooBig ? 1 : 0;
        for (int i = 0; i < n.getChildCount() && found < 2; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) found += count(c, tooBig, depth + 1);
        }
        return found;
    }

    /** The content of the topmost app window under x, y: a menu or dialog over the screen comes first. */
    private AccessibilityNodeInfo topAt(int x, int y) {
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : ui.getWindows()) { // topmost first
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            w.getBoundsInScreen(r);
            if (r.contains(x, y)) return w.getRoot();
        }
        return ui.getRootInActiveWindow();
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, int x, int y, long tooBig, int depth) {
        if (depth > 60) return null;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (!r.contains(x, y) || !n.isVisibleToUser()) return null;
        for (int i = n.getChildCount() - 1; i >= 0; i--) { // later children are drawn on top
            AccessibilityNodeInfo c = n.getChild(i);
            AccessibilityNodeInfo hit = c == null ? null : find(c, x, y, tooBig, depth + 1);
            if (hit != null) return hit;
        }
        // The letters of ARD's search can only be highlighted, not clicked.
        if (n.isEnabled() && n.isFocusable() && !n.isClickable() && depth > 0 && r.width() <= 220 && r.height() <= 120) return n;
        return n.isEnabled() && (n.isClickable() || n.isLongClickable()) && (long) r.width() * r.height() < tooBig ? n : null;
    }

    /**
     * Clicks the first clickable item whose label starts with [label]. When none is on screen yet,
     * scrolls the screen's list on (or, where the app does not scroll for accessibility, calls
     * [nudge], such as a press of Down) a few times and looks again. False when it was not found.
     */
    synchronized boolean clickLabel(String label, Runnable nudge) throws InterruptedException {
        for (int round = 0; round < 6; round++) {
            fresh();
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            if (root != null) {
                AccessibilityNodeInfo hit = labelled(root, label.toLowerCase(java.util.Locale.ROOT), 0);
                if (hit != null) return hit.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                AccessibilityNodeInfo list = scrollable(root, 0);
                if (list == null || !list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) nudge.run();
            }
            Thread.sleep(350);
        }
        return false;
    }

    private static AccessibilityNodeInfo labelled(AccessibilityNodeInfo n, String label, int depth) {
        if (depth > 60) return null;
        CharSequence d = n.getContentDescription() != null ? n.getContentDescription() : n.getText();
        if (d != null && n.isClickable() && n.isVisibleToUser() && d.toString().toLowerCase(java.util.Locale.ROOT).startsWith(label)) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            AccessibilityNodeInfo hit = c == null ? null : labelled(c, label, depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** The outermost list that scrolls up and down (the screen's rows), or null. */
    private static AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n, int depth) {
        if (depth > 60) return null;
        if (n.isScrollable() && n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.height() > r.width() / 3) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            AccessibilityNodeInfo hit = c == null ? null : scrollable(c, depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** Writes the labelled items on screen with their bounds to the log, for diagnostics. */
    synchronized void list() {
        try {
            fresh();
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                System.out.println("window " + w.getType() + " layer " + w.getLayer() + " " + w.getTitle());
                AccessibilityNodeInfo root = w.getRoot();
                if (root != null) list(root, 0);
            }
        } catch (RuntimeException e) {
            System.out.println("list: " + e);
        }
    }

    private static void list(AccessibilityNodeInfo n, int depth) {
        if (depth > 60) return;
        CharSequence label = n.getContentDescription() != null ? n.getContentDescription() : n.getText();
        if (label != null && n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            System.out.println("item " + r.toShortString() + (n.isClickable() ? " click " : " ") + (n.isFocused() ? "focused " : "") + label);
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) list(c, depth + 1);
        }
    }
}
