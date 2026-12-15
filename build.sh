#!/usr/bin/env bash
export LANG=C.UTF-8 LC_ALL=C.UTF-8
set -euo pipefail
cd "$(dirname "$0")"
# CI (GitHub Actions): JAVA_HOME / ANDROID_HOME are provided by the workflow.
# Local: fall back to the toolchain under ~/workspace/android-toolchain.
TC="$HOME/workspace/android-toolchain"
if [ -z "${JAVA_HOME:-}" ] && [ -d "$TC/jdk" ]; then
  export JAVA_HOME="$TC/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$TC/sdk}}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
if [ -z "${OUT:-}" ]; then
  if [ -d "$TC" ]; then
    OUT="$HOME/workspace/your_files/da14585-clock/DA14585-Clock-Console-v15.apk"
  else
    OUT="$PWD/DA14585Clock.apk"
  fi
fi
mkdir -p build/gen build/classes build/dex "$(dirname "$OUT")"

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --java build/gen build/res.zip
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')
cp build/unsigned.apk build/with-dex.apk
(cd build/dex && zip -q -0 ../with-dex.apk classes.dex)
"$BT/zipalign" -f 16384 build/with-dex.apk build/aligned.apk
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" build/aligned.apk
"$BT/apksigner" verify --verbose "$OUT"
"$BT/aapt2" dump badging "$OUT"
ls -lh "$OUT"
