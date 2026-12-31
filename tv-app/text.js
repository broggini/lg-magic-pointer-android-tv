/* The words on screen, in the TV's language: German or English. CONFIG.boxName names the box. */
var TEXT = (function () {
  'use strict';
  var de = /^de/i.test(navigator.language || '');
  var box = CONFIG.boxName || (de ? 'Die Box' : 'The box');
  return de ? {
    newCode: 'Neuen Code festlegen',
    repeat: 'Code zur Bestätigung noch einmal',
    code: 'Code eingeben',
    codeForOff: 'Zum Ausschalten Code eingeben',
    settings: 'Einstellungen',
    askCode: 'Code-Abfrage',
    on: 'An',
    off: 'Aus',
    close: 'Schließen',
    help: 'Zahlen auf der Fernbedienung oder mit dem Zeiger tippen · Zurück löscht',
    differ: 'Die Codes waren verschieden. Bitte neu beginnen.',
    wrong: 'Falscher Code',
    blocked: 'Falscher Code. Bitte 30 s warten.',
    wait: function (s) { return 'Bitte ' + s + ' s warten'; },
    offline: box + ' ist nicht erreichbar'
  } : {
    newCode: 'Choose a code',
    repeat: 'Enter the code once more',
    code: 'Enter the code',
    codeForOff: 'Enter the code to switch it off',
    settings: 'Settings',
    askCode: 'Ask for the code',
    on: 'On',
    off: 'Off',
    close: 'Close',
    help: 'Use the number keys or point and click · Back deletes',
    differ: 'The codes were different. Please start again.',
    wrong: 'Wrong code',
    blocked: 'Wrong code. Please wait 30 s.',
    wait: function (s) { return 'Please wait ' + s + ' s'; },
    offline: box + ' cannot be reached'
  };
})();
