#!/bin/bash
# Desktop unit tests: protocol fixtures, QR parsing, usage maths, decoding of real sticker photos.
set -euo pipefail
cd "$(dirname "$0")"
jdk="${METER_JDK:-/Library/Java/JavaVirtualMachines/microsoft-21.jdk/Contents/Home}"
out=build/test; rm -rf "$out"; mkdir -p "$out"
cp=libs/zxing-core-3.5.3.jar
"$jdk/bin/javac" -encoding UTF-8 -nowarn -cp "$cp" -d "$out" src/com/wyan/meter/Protocol.java src/com/wyan/meter/Usage.java src/com/wyan/meter/QrDecoder.java tests/ProtocolTest.java tests/CoreTest.java
"$jdk/bin/java" -cp "$out" com.wyan.meter.ProtocolTest
"$jdk/bin/java" -Djava.awt.headless=true -cp "$out:$cp" com.wyan.meter.CoreTest
