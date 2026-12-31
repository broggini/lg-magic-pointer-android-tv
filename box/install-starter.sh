#!/bin/sh
# Installs the starter app, which starts the receiver after every restart of the box.
# Usage: box/install-starter.sh <box address>
# Run box/install.sh first. Then answer the question on the TV: tick "Always allow", choose "Allow".
set -e
A="adb -s ${1:?usage: install-starter.sh <box address>}:5555"
cd "$(dirname "$0")"
adb connect "$1:5555" >/dev/null
$A install -r magic-pointer-starter.apk
# Without this, Android may hold back the jobs of an app that nobody opens.
$A shell cmd deviceidle whitelist +local.magicpointer.starter
$A shell am start -n local.magicpointer.starter/.SetupActivity
