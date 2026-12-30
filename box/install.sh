#!/bin/sh
# Puts the receiver on the Android TV box over adb and starts it; writes the TV app's config.
# Usage: box/install.sh <box address> <TV address> [HDMI input of the box, default 1]
# Needs adb (network debugging on the box) and box/bridge.dex (see box/build.sh).
set -e
BOX=${1:?usage: install.sh <box address> <TV address> [HDMI input]}
TV=${2:?usage: install.sh <box address> <TV address> [HDMI input]}
HDMI=${3:-1}
DIR=/data/local/tmp/magicpointer
cd "$(dirname "$0")/.."

# A shared secret: the TV app puts it in its WebSocket address, the receiver refuses others.
if [ ! -s token ]; then
  (umask 077; head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-32 > token)
fi

adb connect "$BOX:5555" >/dev/null
A="adb -s $BOX:5555"
$A shell "mkdir -p $DIR && chmod 700 $DIR"
$A push box/bridge.dex box/start.sh box/buttons.txt box/mouse-apps.txt token "$DIR/" >/dev/null
$A shell "chmod 600 $DIR/token"
$A shell "P=\$(pgrep -f '^magicpointer\$'); [ -n \"\$P\" ] && kill \$P; sleep 1; sh $DIR/start.sh $TV"

# Many boxes switch the TV to their input on any key (HDMI-CEC "one touch play"). Keys the
# receiver injects would then pull the TV out of the app. The box's own remote no longer
# switches the TV on with this off.
$A shell settings put global hdmi_control_one_touch_play_enabled 0

if [ ! -f tv-app/config.js ]; then
  printf "var CONFIG = { box: '%s', port: 42835, token: '%s', input: 'ext://hdmi:%s', boxName: '', lock: true };\n" \
    "$BOX" "$(cat token)" "$HDMI" > tv-app/config.js
  echo "wrote tv-app/config.js"
fi
echo "done: now package and install the TV app (README, step 3)"
