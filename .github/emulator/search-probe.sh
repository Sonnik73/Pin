#!/usr/bin/env bash
# Минимальная проба системного дерева интерфейса. Запускается только в тестовом эмуляторе API 34.
# Её ключ одноразовый, подпись и данные приложения Pin ей недоступны.
set -eu
source_dir=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
cd "$work"
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
android=$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -1)
cat > AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.sonnik.pinprobe">
    <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="34" />
    <application android:allowBackup="false" />
    <instrumentation android:name=".SearchProbe" android:targetPackage="com.sonnik.pinprobe" />
</manifest>
EOF
javac -encoding UTF-8 -source 8 -target 8 -classpath "$android" -d . "$source_dir/SearchProbe.java"
"$tools/d8" --min-api 34 --lib "$android" com/sonnik/pinprobe/SearchProbe.class
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml -o probe.apk
zip -q probe.apk classes.dex
keytool -genkeypair -keystore probe.jks -storepass disposable -keypass disposable -alias probe \
  -keyalg RSA -dname CN=PinProbe -validity 1
"$tools/apksigner" sign --ks probe.jks --ks-pass pass:disposable probe.apk
if [[ ${1:-} == --build-only ]]; then
    "$tools/apksigner" verify probe.apk
    exit 0
fi
adb install -r probe.apk
adb shell am instrument -w com.sonnik.pinprobe/.SearchProbe
adb uninstall com.sonnik.pinprobe
