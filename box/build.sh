#!/bin/bash
# Builds bridge.dex from src/.
# Usage: build.sh <folder with bt/ and pf/ (Android build-tools 34 and platform 34)> <empty output folder>
set -e
T=$(realpath "$1"); O=$(realpath "$2"); J="$T/pf/android-34/android.jar"
cd "$(dirname "$0")"
mkdir -p "$O/classes"
javac -Xlint:all -Xlint:-options -source 11 -target 11 -classpath "$J" -d "$O/classes" src/magicpointer/*.java
java -cp "$T/bt/android-14/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$J" --output "$O" "$O"/classes/magicpointer/*.class
cp "$O/classes.dex" bridge.dex
ls -l bridge.dex
