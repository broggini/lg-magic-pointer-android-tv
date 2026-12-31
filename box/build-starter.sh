#!/bin/bash
# Builds and signs magic-pointer-starter.apk from starter/.
# Usage: build-starter.sh <folder with bt/ and pf/, as for build.sh> <empty output folder>
# The signing key is made on first use (starter.keystore, not in git). Keep it: updates need it.
set -e
T=$(realpath "$1"); O=$(realpath "$2"); J="$T/pf/android-34/android.jar"; BT="$T/bt/android-14"
cd "$(dirname "$0")"
mkdir -p "$O/classes" "$O/gen"
"$BT/aapt2" compile --dir starter/res -o "$O/res.zip"
"$BT/aapt2" link -I "$J" --manifest starter/AndroidManifest.xml --java "$O/gen" -o "$O/raw.apk" "$O/res.zip"
javac -Xlint:all -Xlint:-options -source 11 -target 11 -classpath "$J" -d "$O/classes" \
  starter/src/local/magicpointer/starter/*.java "$O"/gen/local/magicpointer/starter/R.java
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$J" --output "$O" \
  "$O"/classes/local/magicpointer/starter/*.class
(cd "$O" && python3 -c "import zipfile; zipfile.ZipFile('raw.apk','a').write('classes.dex')")
"$BT/zipalign" -f 4 "$O/raw.apk" "$O/aligned.apk"
[ -f starter.keystore ] || (umask 077; keytool -genkeypair -keystore starter.keystore -storepass android \
  -alias starter -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=magic-pointer-starter")
java -jar "$BT/lib/apksigner.jar" sign --ks starter.keystore --ks-pass pass:android \
  --out magic-pointer-starter.apk "$O/aligned.apk"
ls -l magic-pointer-starter.apk
