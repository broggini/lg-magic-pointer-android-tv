/* Copy to config.js and fill in. config.js stays out of git: the token is a secret. */
var CONFIG = {
  box: '192.168.1.50',          // the Android TV box's address
  port: 42835,                  // the receiver's port (start.sh)
  token: 'paste-the-token-here',// the same text as in the box's token file (32 random characters)
  input: 'ext://hdmi:1',        // the TV input the box is on: ext://hdmi:1 to ext://hdmi:4
  boxName: '',                  // shown in messages; empty: "the box"
  lock: true                    // false: no code screen before the box's picture
};
