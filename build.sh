#!/bin/bash
# Builds LongSplit.apk without Gradle: aapt2 + javac + d8 + apksigner.
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BT=$SDK/build-tools/36.0.0
JAR=$(ls -d $SDK/platforms/android-*/android.jar | tail -1)
JDK=${JAVA_HOME:-/snap/android-studio/current/jbr}
export PATH=$JDK/bin:$PATH
rm -rf build && mkdir -p build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -I $JAR --manifest AndroidManifest.xml -o build/base.apk build/res.zip --java build/gen
javac --release 17 -classpath $JAR -d build/classes $(find src build/gen -name '*.java')
$BT/d8 --release --min-api 29 --lib $JAR --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias key -keyalg RSA -validity 10000 -dname CN=LongSplit >/dev/null 2>&1
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --out LongSplit.apk build/aligned.apk
ls -l LongSplit.apk
