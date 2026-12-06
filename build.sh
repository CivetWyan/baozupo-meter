#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
task_jdk="${METER_JDK:-/Library/Java/JavaVirtualMachines/microsoft-21.jdk/Contents/Home}"
task_tools="$PWD/toolchain/sdk/android-15"
task_platform="$PWD/toolchain/sdk/android-35/android.jar"
task_libs="$PWD/libs/zxing-core-3.5.3.jar"
# Keystore password: env METER_KS_PASS, or the first line of the git-ignored file .keystore-pass
ks_pass="${METER_KS_PASS:-$(head -n1 .keystore-pass 2>/dev/null || true)}"
if [ -z "$ks_pass" ]; then echo "Set METER_KS_PASS or create .keystore-pass" >&2; exit 1; fi
export METER_KS_PASS="$ks_pass"
rm -rf build
mkdir -p build/compiled build/gen build/classes build/dex dist
"$task_tools/aapt2" compile --dir res -o build/resources.zip
"$task_tools/aapt2" link -o build/resources.apk -I "$task_platform" --manifest AndroidManifest.xml --java build/gen --auto-add-overlay build/resources.zip
find src build/gen -name '*.java' > build/sources.txt
"$task_jdk/bin/javac" -encoding UTF-8 -source 8 -target 8 -nowarn -classpath "$task_platform:$task_libs" -d build/classes @build/sources.txt
"$task_jdk/bin/jar" cf build/classes.jar -C build/classes .
JAVA_HOME="$task_jdk" "$task_tools/d8" --release --lib "$task_platform" --min-api 31 --output build/dex build/classes.jar "$task_libs"
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q -u ../unsigned.apk classes.dex)
"$task_tools/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f meter-signing.jks ]; then
    "$task_jdk/bin/keytool" -genkeypair -keystore meter-signing.jks -storepass "$ks_pass" -keypass "$ks_pass" -alias meter -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Baozupo Meter" >/dev/null 2>&1
fi
JAVA_HOME="$task_jdk" "$task_tools/apksigner" sign --ks meter-signing.jks --ks-key-alias meter --ks-pass env:METER_KS_PASS --key-pass env:METER_KS_PASS --out dist/BaozupoMeter.apk build/aligned.apk
JAVA_HOME="$task_jdk" "$task_tools/apksigner" verify dist/BaozupoMeter.apk
printf 'Built %s/dist/BaozupoMeter.apk\n' "$PWD"
