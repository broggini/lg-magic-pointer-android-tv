# LG Magic Pointer for Android TV

Use an **LG Magic Remote** (the pointer remote of LG webOS TVs) on an **Android TV box** plugged
into the TV, so one remote does everything: point at a tile and click it, use the ring and the
wheel, open apps with the colour buttons.

It has two parts:

- a **webOS app** on the TV that shows the box's HDMI picture full screen and sends the remote's
  pointer, wheel and buttons over the network, and
- a small **receiver** on the box, started over adb as the shell user (no root), that turns them
  into input there.

```
Magic Remote ──► LG TV: webOS app (shows HDMI, reads pointer/keys) ──WebSocket──► box: receiver ──► Android input
```

## What it does

| On the remote | On the box |
| --- | --- |
| Move the remote | The TV's cursor moves over the box's picture, and a glowing frame shows the item a click would open. Nothing on the box moves. |
| Click (wheel) while the cursor shows | Clicks the item under the cursor. The item opens without the highlight or the page jumping. |
| Hold the wheel down for 0.6 s | Long click: the app's menu for that item, such as a launcher's tile menu. |
| Ring arrows, OK after an arrow | The usual highlight navigation. The TV hides the cursor after an arrow, and OK then acts on the highlight. |
| Turn the wheel | One step up or down per notch. |
| Back | Back. Held for 0.6 s: Home. |
| Colour buttons | Whatever `box/buttons.txt` says: open an app or press a key. |
| Blue, held for 0.6 s | The settings: switch the code screen on or off. |
| Number and media keys, channel up and down | Passed through. |

How the clicks are delivered:

- **Accessibility click.** The receiver finds the item under the cursor through Android's
  accessibility interface (UiAutomation) and asks it to click. This works in launchers and most
  apps, even ones that ignore touch.
- **Prime Video** draws everything itself and doesn't report its items. The receiver finds the
  films and the letters of its search in a picture of the screen: point at one and press OK. Its
  menu on the left needs the arrows.
- **Netflix** doesn't report its items either, and doesn't let its picture be read. The letters of
  its search can be typed by pointing, as they always stand in the same place. For films use the
  arrows: after an arrow press, OK opens the highlighted one.
- **Unreported screens.** While an app shows something it doesn't report, such as a launcher's
  tile menu, the click also acts as OK. This keeps it from reaching a tile hidden underneath.
- **A click on empty space** does nothing.
- **Browsers** listed in `box/mouse-apps.txt` get a real mouse, so their own cursor follows.
- **The on-screen keyboard** (Gboard) can be typed on by pointing. Letters are sent as key presses;
  for other keys the highlight moves there first, which takes a moment. Search letters that an app
  brings itself (Disney+, ARD) work too.

Also included:

- **Optional code screen.** The TV app can ask for a 4-digit code before it shows the box. The
  code is chosen on the first start and stored on the TV only as a salted SHA-256 hash.
  Hold the blue button for the settings; switching the code off there takes the code, and
  switching it on again asks for the new code to use from then on.
  For a forgotten code, `homeassistant/reset-code.yaml` makes the app ask for a new one, or run
  `ares-launch -d <your TV> -p '{"newCode":"1"}' local.magicpointer` with a new value each time.
- **No TV screensaver.** While the box's picture is showing, the TV's own screensaver is held off,
  so the box's screensaver shows instead.
- **Picture recovery.** If the box was asleep or the signal dropped, the picture comes back by
  itself.

## Requirements

- An LG webOS TV with a Magic Remote, in **Developer Mode** (LG's "Developer Mode" app and a free
  LG developer account). Dev Mode ends after a while unless it is extended in that app.
- The webOS CLI (`npm install -g @webos-tools/cli`): `ares-setup-device`, `ares-package`,
  `ares-install`.
- An Android TV box (Android 11 or later) with **network debugging** (adb over Wi-Fi or Ethernet).
- `adb` on your computer.
- To build the receiver yourself: JDK 11+, Android platform 34 (`android.jar`) and build-tools 34 (`d8`).

## Install

1. **Build the receiver.** You can skip this if you use a released `bridge.dex`.
   ```sh
   box/build.sh <folder with bt/ and pf/> <empty output folder>
   ```
   `bt/android-14` holds build-tools 34 (`lib/d8.jar`), and `pf/android-34` holds `android.jar`.

2. **Put it on the box and start it.**
   ```sh
   box/install.sh <box address> <TV address> [HDMI input of the box]
   ```
   The script does four things:
   - creates the shared `token`;
   - copies the receiver and its settings to `/data/local/tmp/magicpointer/` on the box;
   - starts the receiver, which accepts only the TV's address (and loopback);
   - turns off the box's HDMI-CEC "one touch play" (see Notes) and writes `tv-app/config.js`.

3. **Package the TV app and install it.**
   ```sh
   tools/package-tv-app.sh out "Magic Pointer"
   ares-install -d <your TV> out/local.magicpointer_*.ipk
   ares-launch -d <your TV> local.magicpointer
   ```
   On the first start, choose the code. With `lock: false` in `config.js` there is no code screen.

4. **Optional:** have Home Assistant open the app whenever the TV switches to the box
   (`homeassistant/open-app-on-hdmi.yaml`).

5. **Start the receiver by itself after a restart of the box.** The receiver needs adb's rights, so
   a small app without a tile connects to the box's own debugging port and runs `start.sh`: after
   every boot, and every 15 minutes in case the receiver stopped.
   ```sh
   box/build-starter.sh <folder with bt/ and pf/> <empty output folder>
   box/install-starter.sh <box address>
   ```
   Android then asks on the TV whether to allow debugging. Tick "Always allow from this computer"
   and choose "Allow". The app's adb key gives full adb access to the box; it stays in the app's
   private folder. Network debugging must stay on across restarts, on port 5555.

   Without the app, run `adb shell sh /data/local/tmp/magicpointer/start.sh` after each restart.

## Configuration

`tv-app/config.js` on the TV (see `config.example.js`): `box`, `port`, `token`, `input`
(`ext://hdmi:1` to `ext://hdmi:4`), `boxName`, `lock`.

On the box, in `/data/local/tmp/magicpointer/`:

- `buttons.txt`: what the red, green, yellow and blue buttons do, as steps separated by commas.
  - `app:<package>/<activity>` opens an app.
  - `key:<Android key code>` presses a key, for example `3` for Home.
  - `wait:<ms>` waits.
  - `click:<label>` clicks the item whose label starts with that text, scrolling down to it if
    needed. For example, `key:3, wait:900, click:All apps` opens Lounge's list of all apps.

  Launchers can't learn these buttons in their own settings: Android doesn't pass injected keys
  to accessibility services, which is how launchers read remote buttons.
- `mouse-apps.txt`: apps that get a real mouse, one package per line.
- `log.txt`: the receiver's log.

## Protocol

The TV app opens `ws://<box>:<port>/<token>` and sends text frames. x and y run from 0 to 1.

```
m x y            pointer moved
d x y / u x y    wheel pressed / let go while the cursor shows
w x y ticks      wheel turned, positive is up
k code down rep  Android key code, down 1 or 0, repeat count
b red|green|yellow|blue
p                keep-alive, every 5 s
v text           a line for the log
l                writes the items on screen to the log (diagnostics)
```

The receiver answers `h x1 y1 x2 y2` with the item under the cursor, which the TV app frames,
or `h` when there is none.

To test from a computer: `adb forward tcp:42835 tcp:42835` and connect to `127.0.0.1`.
Loopback connections are always accepted and run beside the TV's.

## Notes and limits

- **HDMI-CEC one touch play.** Many boxes switch the TV to their own input on every key press,
  and injected keys count too. That pulls the TV out of the app, so `install.sh` turns the setting
  off. As a result, the box's own remote no longer turns the TV on or switches its input.
- **LG input lock.** The TV's own input lock (a PIN before an HDMI input) blacks out the picture
  inside apps, even after it was entered. Use the app's code screen instead.
- **Key-only screens.** Some screens report nothing to accessibility, such as Lounge's settings
  panels and menus. A click there acts as OK on the highlight, so use the ring.
- **What the token protects.** It keeps other devices on the network from sending input. Anyone
  who can read the TV app's files or the box's adb can see it.

## License

MIT. Not affiliated with or endorsed by LG Electronics; "LG", "webOS" and "Magic Remote" are
their trademarks and are used here only to say what this works with.
