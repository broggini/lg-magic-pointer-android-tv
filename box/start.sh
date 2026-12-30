#!/system/bin/sh
# Starts the receiver unless it is already running. Run by the adb shell user:
#   adb shell sh /data/local/tmp/magicpointer/start.sh <TV address>
# The folder holds bridge.dex, token, buttons.txt and mouse-apps.txt; the log goes to log.txt there.
DIR=/data/local/tmp/magicpointer
PORT=42835
TV=${1:-$(cat "$DIR/tv-address" 2>/dev/null)}
[ -n "$TV" ] || { echo "usage: start.sh <TV address>"; exit 1; }
echo "$TV" > "$DIR/tv-address"
pgrep -f '^magicpointer$' >/dev/null && { echo already running; exit 0; }
cd "$DIR" || exit 1
CLASSPATH="$DIR/bridge.dex" setsid nohup app_process / --nice-name=magicpointer magicpointer.Bridge "$PORT" "$DIR" "$TV" > log.txt 2>&1 < /dev/null &
sleep 2; cat log.txt
