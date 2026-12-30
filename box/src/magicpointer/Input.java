package magicpointer;

import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

/** Puts keys, taps and mouse events into the box's input, as the shell user may. */
final class Input {
    private final Object manager;
    private final Method inject;
    private long keyDownTime;

    Input() throws Exception {
        Class<?> c;
        try {
            c = Class.forName("android.hardware.input.InputManagerGlobal"); // Android 14 and later
        } catch (ClassNotFoundException e) {
            c = Class.forName("android.hardware.input.InputManager");
        }
        manager = c.getMethod("getInstance").invoke(null);
        inject = c.getMethod("injectInputEvent", InputEvent.class, int.class);
    }

    void key(int code, boolean down, int repeat) throws Exception {
        long now = SystemClock.uptimeMillis();
        if (down && repeat == 0) keyDownTime = now;
        send(new KeyEvent(keyDownTime, now, down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, code, repeat, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD));
    }

    void press(int code) throws Exception {
        key(code, true, 0);
        key(code, false, 0);
    }

    /** Types one character as a keyboard would; false when no key has it. */
    boolean text(String c) throws Exception {
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(c.toCharArray());
        if (events == null) return false;
        for (KeyEvent e : events) {
            long now = SystemClock.uptimeMillis();
            send(new KeyEvent(now, now, e.getAction(), e.getKeyCode(), 0, e.getMetaState(),
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD));
        }
        return true;
    }

    /** A finger on the screen: what apps and the on-screen keyboard take as a tap. */
    void touch(int action, int x, int y, long downTime) throws Exception {
        MotionEvent.PointerCoords c = coords(x, y, action == MotionEvent.ACTION_UP ? 0 : 1);
        motion(downTime, action, MotionEvent.TOOL_TYPE_FINGER, c, 0, InputDevice.SOURCE_TOUCHSCREEN);
    }

    /** A mouse, for apps that draw their own cursor such as browsers. */
    void mouse(int action, int x, int y, long downTime, boolean buttonDown, float scroll) throws Exception {
        MotionEvent.PointerCoords c = coords(x, y, buttonDown ? 1 : 0);
        if (scroll != 0) c.setAxisValue(MotionEvent.AXIS_VSCROLL, scroll);
        MotionEvent e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[] {pointer(MotionEvent.TOOL_TYPE_MOUSE)},
                new MotionEvent.PointerCoords[] {c}, 0, buttonDown ? MotionEvent.BUTTON_PRIMARY : 0, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        if (action == MotionEvent.ACTION_BUTTON_PRESS || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            MotionEvent.class.getMethod("setActionButton", int.class).invoke(e, MotionEvent.BUTTON_PRIMARY);
        }
        send(e);
        e.recycle();
    }

    private void motion(long downTime, int action, int tool, MotionEvent.PointerCoords c, int buttons, int source) throws Exception {
        MotionEvent e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[] {pointer(tool)},
                new MotionEvent.PointerCoords[] {c}, 0, buttons, 1, 1, 0, 0, source, 0);
        send(e);
        e.recycle();
    }

    private static MotionEvent.PointerProperties pointer(int tool) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = tool;
        return p;
    }

    private static MotionEvent.PointerCoords coords(int x, int y, float pressure) {
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x;
        c.y = y;
        c.pressure = pressure;
        c.size = 1;
        return c;
    }

    private void send(InputEvent e) throws Exception {
        inject.invoke(manager, e, 0); // 0: do not wait for the app
    }

    private Object power;
    private Method userActivity;
    private long wokeAt;

    /**
     * Tells the box someone is using it, as a real remote's presses do, so that neither its
     * screensaver nor its sleep starts while only the pointer moves. At most every 5 seconds.
     */
    void stillUsed() {
        long now = SystemClock.uptimeMillis();
        if (now - wokeAt < 5000) return;
        wokeAt = now;
        try {
            if (power == null) {
                Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "power");
                power = Class.forName("android.os.IPowerManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
                for (Method m : power.getClass().getMethods()) if (m.getName().equals("userActivity")) userActivity = m;
            }
            if (userActivity.getParameterTypes().length == 4) userActivity.invoke(power, 0, now, 0, 0); // displayId, time, event, flags
            else userActivity.invoke(power, now, 0, 0);
        } catch (Exception e) {
            System.out.println("userActivity: " + e);
        }
    }
}
