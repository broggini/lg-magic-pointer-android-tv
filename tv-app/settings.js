/* The settings, opened by holding the blue button: whether the code is asked for. */
var Settings = (function () {
  'use strict';
  var el = document.getElementById('menu'), open = false, at = 0;

  function rows() {
    var r = [];
    if (CONFIG.lock !== false) r.push({ label: TEXT.askCode, value: Lock.wanted() ? TEXT.on : TEXT.off, act: toggle });
    r.push({ label: TEXT.close, act: close });
    return r;
  }

  /* Switching off takes the code, so nobody can do it who does not know it. Switching on asks for the code to use from then on. */
  function toggle() {
    var on = !Lock.wanted();
    (on ? Lock.choose : Lock.ask)(function (done) { if (done) Lock.setWanted(on); if (open) draw(); });
  }

  function draw() {
    el.innerHTML = '';
    var h = document.createElement('h1'); h.textContent = TEXT.settings; el.appendChild(h);
    rows().forEach(function (r, i) {
      var d = document.createElement('div'), l = document.createElement('span'), v = document.createElement('span');
      d.className = 'row' + (i === at ? ' at' : '');
      l.textContent = r.label;
      v.textContent = r.value || ''; v.className = 'value';
      d.appendChild(l); d.appendChild(v);
      d.addEventListener('mousemove', function () { if (at !== i) { at = i; mark(); } });
      d.addEventListener('click', r.act);
      el.appendChild(d);
    });
    el.style.display = 'block';
  }
  function mark() {
    var d = el.querySelectorAll('.row');
    for (var i = 0; i < d.length; i++) d[i].className = 'row' + (i === at ? ' at' : '');
  }
  function close() { open = false; el.style.display = 'none'; }

  /** Takes the remote's keys while the settings are up. True when the key was for them. */
  function key(e, down) {
    if (!open) return false;
    if (down && !e.repeat) {
      var r = rows();
      if (e.keyCode === 38 || e.keyCode === 40) { at = Math.max(0, Math.min(r.length - 1, at + (e.keyCode === 38 ? -1 : 1))); mark(); }
      else if (e.keyCode === 13) r[at].act();
      else if (e.keyCode === 461) close();
    }
    e.preventDefault(); e.stopPropagation();
    return true;
  }

  return {
    open: function () { if (Lock.isOpen()) { open = true; at = 0; draw(); } },
    close: close,
    isOpen: function () { return open; },
    key: key
  };
})();
