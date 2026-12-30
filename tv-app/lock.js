/*
 * Code screen: the box's picture and the remote's buttons only reach the box after the right code.
 * The code is chosen on the TV the first time and kept there only as a salted SHA-256 hash.
 * CONFIG.lock = false leaves it out.
 */
var Lock = (function () {
  'use strict';
  var KEY = 'magicpointer.code', RELOCK_MS = 60000, TRIES = 3, WAIT_MS = 30000;
  var el, dots, title, hint, entry = '', first = null, wrong = 0, blockedUntil = 0, open = false, hiddenAt = 0, onOpen;

  function sha256(text) {
    function r(n, x) { return (x >>> n) | (x << (32 - n)); }
    var k = [], h = [], i, j, p = 2, n = 0;
    function prime(v) { for (var d = 2; d * d <= v; d++) if (v % d === 0) return false; return true; }
    while (n < 64) { if (prime(p)) { if (n < 8) h[n] = (Math.pow(p, 1 / 2) * 4294967296) | 0; k[n++] = (Math.pow(p, 1 / 3) * 4294967296) | 0; } p++; }
    var b = unescape(encodeURIComponent(text)), w = [], l = b.length * 8;
    for (i = 0; i < b.length; i++) w[i >> 2] |= b.charCodeAt(i) << (24 - (i % 4) * 8);
    w[l >> 5] |= 0x80 << (24 - l % 32); w[((l + 64 >> 9) << 4) + 15] = l;
    for (j = 0; j < w.length; j += 16) {
      var a = h.slice(0), m = [];
      for (i = 0; i < 64; i++) {
        if (i < 16) m[i] = w[j + i] | 0;
        else m[i] = (r(17, m[i - 2]) ^ r(19, m[i - 2]) ^ (m[i - 2] >>> 10)) + m[i - 7] + (r(7, m[i - 15]) ^ r(18, m[i - 15]) ^ (m[i - 15] >>> 3)) + m[i - 16] | 0;
        var t1 = a[7] + (r(6, a[4]) ^ r(11, a[4]) ^ r(25, a[4])) + ((a[4] & a[5]) ^ (~a[4] & a[6])) + k[i] + m[i] | 0;
        var t2 = (r(2, a[0]) ^ r(13, a[0]) ^ r(22, a[0])) + ((a[0] & a[1]) ^ (a[0] & a[2]) ^ (a[1] & a[2])) | 0;
        a = [t1 + t2 | 0, a[0], a[1], a[2], a[3] + t1 | 0, a[4], a[5], a[6]];
      }
      for (i = 0; i < 8; i++) h[i] = h[i] + a[i] | 0;
    }
    return h.map(function (x) { return ('00000000' + (x >>> 0).toString(16)).slice(-8); }).join('');
  }
  function stored() { try { return JSON.parse(localStorage.getItem(KEY)); } catch (e) { return null; } }
  function save(code) {
    var salt = Math.random().toString(36).slice(2) + Date.now().toString(36);
    localStorage.setItem(KEY, JSON.stringify({ salt: salt, hash: sha256(salt + code) }));
  }

  function draw() {
    var s = stored();
    title.textContent = !s ? (first === null ? TEXT.newCode : TEXT.repeat) : TEXT.code;
    var d = ''; for (var i = 0; i < 4; i++) d += i < entry.length ? '●' : '○';
    dots.textContent = d;
  }
  function say(text) { hint.textContent = text || ''; }

  function digit(n) {
    if (Date.now() < blockedUntil) { say(TEXT.wait(Math.ceil((blockedUntil - Date.now()) / 1000))); return; }
    if (entry.length >= 4) return;
    entry += n; draw();
    if (entry.length === 4) setTimeout(check, 150);
  }
  function check() {
    var s = stored(), code = entry; entry = '';
    if (!s) {
      if (first === null) { first = code; say(''); }
      else if (first === code) { save(code); first = null; unlock(); return; }
      else { first = null; say(TEXT.differ); }
    } else if (sha256(s.salt + code) === s.hash) { wrong = 0; unlock(); return; }
    else {
      wrong++;
      if (wrong >= TRIES) { wrong = 0; blockedUntil = Date.now() + WAIT_MS; say(TEXT.blocked); }
      else say(TEXT.wrong);
    }
    draw();
  }
  function unlock() { open = true; say(''); el.style.display = 'none'; if (onOpen) onOpen(); }
  function lock() { open = false; entry = ''; first = null; say(''); draw(); el.style.display = 'flex'; }

  function build() {
    el = document.getElementById('lock'); title = document.getElementById('lockTitle'); dots = document.getElementById('lockDots'); hint = document.getElementById('lockHint');
    document.getElementById('lockSmall').textContent = TEXT.help;
    var pad = document.getElementById('lockPad');
    ['1','2','3','4','5','6','7','8','9','⌫','0',''].forEach(function (c) {
      var b = document.createElement('div'); b.className = 'k' + (c ? '' : ' none'); b.textContent = c;
      if (c) b.addEventListener('click', function () { if (c === '⌫') { entry = entry.slice(0, -1); draw(); } else digit(c); });
      pad.appendChild(b);
    });
  }

  /** Takes the remote's keys while the code screen is up. True when the key was for the code screen. */
  function key(e, down) {
    if (open) return false;
    if (down) {
      if (e.keyCode >= 48 && e.keyCode <= 57) digit(String(e.keyCode - 48));
      else if (e.keyCode === 461 || e.keyCode === 8) { entry = entry.slice(0, -1); draw(); }
    }
    e.preventDefault(); e.stopPropagation();
    return true;
  }

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) hiddenAt = Date.now();
    else if (open && CONFIG.lock !== false && Date.now() - hiddenAt > RELOCK_MS) lock();
  });

  return {
    start: function (whenOpen) {
      onOpen = whenOpen;
      build();
      if (CONFIG.lock === false) unlock(); else lock();
    },
    isOpen: function () { return open; },
    key: key
  };
})();
