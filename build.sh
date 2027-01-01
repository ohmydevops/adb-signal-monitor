#!/bin/sh
set -eu
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
export JAVA_HOME=${JAVA_HOME:-"/Applications/Android Studio.app/Contents/jbr/Contents/Home"}
jar=$(ls "$sdk"/platforms/android-*/android.jar | sort | tail -1)
d8=$(ls "$sdk"/build-tools/*/d8 | sort | tail -1)
mkdir -p build
"$JAVA_HOME/bin/javac" -source 11 -target 11 -cp "$jar" -d build Probe.java RouteProvider.java
bt=$(dirname "$d8")
"$d8" --min-api 33 --lib "$jar" --output build build/local/signalmonitor/probe/Probe*.class build/local/signalmonitor/probe/RouteProvider.class
"$bt/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o build/base.apk
(cd build && zip -q base.apk classes.dex)
"$bt/zipalign" -f 4 build/base.apk build/aligned.apk
if [ ! -f build/debug.jks ]; then
"$JAVA_HOME/bin/keytool" -genkeypair -alias probe -keystore build/debug.jks -storepass android -keypass android -dname CN=LocalProbe -keyalg RSA -validity 3650
fi
"$bt/apksigner" sign --ks build/debug.jks --ks-pass pass:android --out build/probe.apk build/aligned.apk
