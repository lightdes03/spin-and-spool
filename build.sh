#!/bin/bash
# Build the Spin & Spool APK with plain Android SDK tools (no Gradle). Works in Git Bash, macOS and Linux.
#
#   ANDROID_SDK  path to the Android SDK (needs build-tools 36.0.0 and platforms/android-34)
#   JAVA_HOME    a JDK 17
#   KS_PASS      password for keystore.jks (a new keystore is made on the first build)
#
# app/assets already holds the rendered layers. To re-render them, run the Blender scripts in blender/
# into cfull/ (cassette), tfull/ (turntable), hero_c/ and hero_t/ (picker icons); this script then
# rebuilds app/assets from those folders.
set -e
SDK="${ANDROID_SDK:-$LOCALAPPDATA/Android/Sdk}"
BT="$SDK/build-tools/36.0.0"
JAR="$SDK/platforms/android-34/android.jar"
KS_PASS="${KS_PASS:?set KS_PASS to your keystore password}"
tool() { for e in "" .exe .bat; do [ -f "$1$e" ] && { echo "$1$e"; return; }; done; echo "missing $1" >&2; exit 1; }
AAPT2=$(tool "$BT/aapt2"); D8=$(tool "$BT/d8"); ZIPALIGN=$(tool "$BT/zipalign"); APKSIGNER=$(tool "$BT/apksigner")
JAVAC=$(tool "$JAVA_HOME/bin/javac"); KEYTOOL=$(tool "$JAVA_HOME/bin/keytool")

rm -rf build && mkdir -p build/gen build/classes build/dex
if [ -d cfull ] && [ -d tfull ]; then
    python -I make_assets.py cfull app/assets app/res/mipmap-xxhdpi/ic_launcher.png
fi

"$AAPT2" compile --dir app/res -o build/res.zip
"$AAPT2" link -o build/base.apk -I "$JAR" --manifest app/AndroidManifest.xml \
    build/res.zip -A app/assets --java build/gen \
    --min-sdk-version 29 --target-sdk-version 34 --version-code 1 --version-name 1.0 -0 png

"$JAVAC" -source 8 -target 8 -bootclasspath "$JAR" -Xlint:-options -encoding UTF-8 \
    -d build/classes build/gen/app/clearwalkman/R.java app/src/app/clearwalkman/*.java

"$D8" --lib "$JAR" --min-api 29 --output build/dex $(find build/classes -name '*.class')
(cd build/dex && python -c "import zipfile; z=zipfile.ZipFile('../base.apk','a'); z.write('classes.dex'); z.close()")

"$ZIPALIGN" -f -p 4 build/base.apk build/aligned.apk
KS=keystore.jks
[ -f $KS ] || "$KEYTOOL" -genkeypair -keystore $KS -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias cw -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Spin and Spool"
"$APKSIGNER" sign --ks $KS --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
    --out build/SpinAndSpool.apk build/aligned.apk
"$APKSIGNER" verify build/SpinAndSpool.apk && ls -la build/SpinAndSpool.apk
