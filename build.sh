#!/bin/bash
# Builds TapRemote.apk. Needs, from Ubuntu 24.04: aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 openjdk-21-jdk
# key.p12 signs the app. Keep it: Android only installs an update over the old version if the key is the same.
set -e
cd "$(dirname "$0")"
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build && mkdir -p build/gen build/stubs build/classes
[ -f key.p12 ] || keytool -genkeypair -keystore key.p12 -storetype PKCS12 -storepass tapremote -alias app -keyalg RSA -keysize 2048 -validity 20000 -dname "CN=Tap Remote"
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -A assets -I $SDK -F build/res.apk
javac -nowarn -source 8 -target 8 -bootclasspath $SDK -d build/stubs $(find stubs -name '*.java')
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath $SDK -cp build/stubs -d build/classes $(find src build/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
(cd build && cp res.apk unsigned.apk && aapt add unsigned.apk classes.dex > /dev/null)
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
apksigner sign --ks key.p12 --ks-pass pass:tapremote --ks-key-alias app --min-sdk-version 26 --out TapRemote.apk build/aligned.apk
rm -f TapRemote.apk.idsig
echo "Built TapRemote.apk"
