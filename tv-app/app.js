/* Shows the box's picture and sends the Magic Remote's pointer and buttons to the receiver on the box. */
(function () {
  'use strict';
  var KEYS = {
    37: 21, 38: 19, 39: 22, 40: 20, 13: 23,          // ring and wheel
    415: 126, 19: 127, 413: 86, 412: 89, 417: 90,    // play, pause, stop, rewind, fast forward
    33: 166, 34: 167                                 // channel up, down
  };
  var COLOURS = { 403: 'red', 404: 'green', 405: 'yellow', 406: 'blue' };   // what each does is set on the box (buttons.txt)
  var BACK = 461, BLUE = 406, HOLD_MS = 600, held = null;
  for (var n = 0; n < 10; n++) KEYS[48 + n] = 7 + n;

  var note = document.getElementById('note'), frame = document.getElementById('hover');
  var socket = null, waiting = null, move = null, asked = false, wait = 500, lostAt = 0;

  /* "h x1 y1 x2 y2" from the box: the item a click would open. "h" alone: none. */
  function showFrame(text) {
    var p = text.split(' ');
    if (p[0] !== 'h') return;
    if (p.length < 5 || !cursorShown || Settings.isOpen()) { frame.style.display = 'none'; return; }
    // A few pixels outside the item, so the frame does not cover its edge.
    frame.style.left = 'calc(' + p[1] * 100 + '% - 7px)';
    frame.style.top = 'calc(' + p[2] * 100 + '% - 7px)';
    frame.style.width = 'calc(' + (p[3] - p[1]) * 100 + '% + 14px)';
    frame.style.height = 'calc(' + (p[4] - p[2]) * 100 + '% + 14px)';
    frame.style.display = 'block';
  }
  function hideFrame() { frame.style.display = 'none'; }

  /* The TV hides its cursor after a button press and shows it again when the remote moves. */
  var cursorShown = true;
  document.addEventListener('cursorStateChange', function (e) {
    cursorShown = !!(e.detail && e.detail.visibility);
    if (!cursorShown) hideFrame();
  });

  function say(text) { note.textContent = text; note.style.display = text ? 'block' : 'none'; }
  function send(text) { if (Lock.isOpen() && !Settings.isOpen() && socket && socket.readyState === 1) socket.send(text); }
  function spot(e) { return (e.clientX / window.innerWidth).toFixed(4) + ' ' + (e.clientY / window.innerHeight).toFixed(4); }

  function connect() {
    clearTimeout(waiting);
    if (document.hidden || (socket && socket.readyState < 2)) return;
    var s = socket = new WebSocket('ws://' + CONFIG.box + ':' + CONFIG.port + '/' + CONFIG.token);
    s.onopen = function () {
      // Back after a long break (the box was asleep): its picture has to be opened again.
      if (lostAt && Date.now() - lostAt > 10000 && Lock.isOpen()) picture(true);
      wait = 500; lostAt = 0; say('');
    };
    s.onmessage = function (e) { if (s === socket && typeof e.data === 'string') showFrame(e.data); };
    s.onclose = function () {
      if (s !== socket) return;
      hideFrame();
      socket = null;
      if (document.hidden) return;
      lostAt = lostAt || Date.now();
      if (Date.now() - lostAt > 3000) say(TEXT.offline);
      waiting = setTimeout(connect, wait);
      wait = Math.min(wait * 2, 5000);
    };
  }

  function flush() { asked = false; if (move) { send('m ' + move); move = null; } }

  document.addEventListener('mousemove', function (e) {
    cursorShown = true;
    move = spot(e);
    if (!asked) { asked = true; requestAnimationFrame(flush); }
  });
  document.addEventListener('mousedown', function (e) { if (e.button === 0) { flush(); send('d ' + spot(e)); } });
  document.addEventListener('mouseup', function (e) { if (e.button === 0) { flush(); send('u ' + spot(e)); } });
  document.addEventListener('wheel', function (e) { send('w ' + spot(e) + ' ' + (e.deltaY < 0 ? 1 : -1)); });

  /* Back is Back, and held it is the box's Home. */
  function back(down) {
    if (down) {
      if (held) return;
      held = setTimeout(function () { held = 'done'; send('k 3 1 0'); send('k 3 0 0'); }, HOLD_MS);
    } else {
      if (held && held !== 'done') { clearTimeout(held); send('k 4 1 0'); send('k 4 0 0'); }
      held = null;
    }
  }

  /* Blue is its colour button when let go; held it opens the settings. */
  var blueHeld = null;
  function blue(down) {
    if (down) {
      if (blueHeld) return;
      blueHeld = setTimeout(function () { blueHeld = 'done'; hideFrame(); Settings.open(); }, HOLD_MS);
    } else {
      if (blueHeld && blueHeld !== 'done') { clearTimeout(blueHeld); send('b blue'); }
      blueHeld = null;
    }
  }

  function key(e, down) {
    if (e.keyCode === BLUE && !down && blueHeld === 'done') { blueHeld = null; return; }
    if (Lock.key(e, down) || Settings.key(e, down)) return;
    if (down) hideFrame();
    if (e.keyCode === BACK || COLOURS[e.keyCode]) {
      e.preventDefault();
      e.stopPropagation();
      if (e.keyCode === BACK) back(down); else if (e.keyCode === BLUE) blue(down); else if (down && !e.repeat) send('b ' + COLOURS[e.keyCode]);
      return;
    }
    var code = KEYS[e.keyCode];
    if (!code) return;
    e.preventDefault();
    e.stopPropagation();
    key.count = down && e.repeat ? (key.count || 0) + 1 : 0;
    send('k ' + code + ' ' + (down ? 1 : 0) + ' ' + (down ? key.count : 0));
  }
  document.addEventListener('keydown', function (e) { key(e, true); }, true);
  document.addEventListener('keyup', function (e) { key(e, false); }, true);

  /* The picture only plays while the code screen is open; it stops whenever the app leaves the screen. */
  var video = document.getElementById('v'), showing = false, retry = null, loadedAt = 0;

  function picture(on) {
    showing = on;
    clearTimeout(retry);
    if (on) {
      if (!video.firstChild) {
        var s = document.createElement('source');
        s.type = 'service/webos-external';
        s.src = CONFIG.input || 'ext://hdmi:1';
        video.appendChild(s);
      }
      loadedAt = Date.now();
      video.load();
      video.play();
    } else {
      video.pause();
      while (video.firstChild) video.removeChild(video.firstChild);
      video.load();
    }
    holdScreensaver(on);
  }

  /* When the input loses its signal for a while, the TV ends the video: open it again. */
  ['error', 'ended'].forEach(function (type) {
    video.addEventListener(type, function () {
      if (!showing || document.hidden || Date.now() - loadedAt < 1500) return;
      clearTimeout(retry);
      retry = setTimeout(function () { if (showing && !document.hidden) picture(true); }, 2000);
    });
  });

  /*
   * The TV puts its own screensaver over apps whose remote has rested a while. While the box's
   * picture shows, the box decides (it has its own screensaver), so the TV is asked to hold off.
   */
  var saver = null, answer = null;

  function holdScreensaver(on) {
    if (typeof PalmServiceBridge === 'undefined') return;
    if (saver) { try { saver.cancel(); } catch (e) { } saver = null; }
    if (!on) return;
    var name = 'magicpointer-' + Date.now();   // a closed app's name stays registered for a while
    saver = new PalmServiceBridge();
    saver.onservicecallback = function (text) {
      var r;
      try { r = JSON.parse(text); } catch (e) { return; }
      if (!r.timestamp) return;
      answer = new PalmServiceBridge();   // kept, so that it lives until the TV has its answer
      answer.onservicecallback = function () { };
      answer.call('luna://com.webos.service.tvpower/power/responseScreenSaverRequest',
        JSON.stringify({ clientName: name, ack: false, timestamp: r.timestamp }));
    };
    saver.call('luna://com.webos.service.tvpower/power/registerScreenSaverRequest', JSON.stringify({ subscribe: true, clientName: name }));
  }

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      if (blueHeld && blueHeld !== 'done') clearTimeout(blueHeld);
      blueHeld = null;
      Settings.close();
      hideFrame();
      picture(false);
      var s = socket;
      socket = null;
      if (s) s.close();
      say('');
      return;
    }
    if (Lock.isOpen()) picture(true);
    connect();
  });
  document.addEventListener('webOSRelaunch', function (e) {
    if (Lock.reset(e.detail)) { Settings.close(); hideFrame(); picture(false); }
  });
  setInterval(function () { send('p'); }, 5000);
  Lock.start(function () { picture(true); connect(); });
})();
