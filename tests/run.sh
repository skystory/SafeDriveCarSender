#!/usr/bin/env bash
# PC 시험. PLATFORM_JAR 에 android.jar(API 19 이상)를 지정한다.
set -eu
cd "$(dirname "$0")/.."
: "${PLATFORM_JAR:?PLATFORM_JAR 에 android.jar 경로를 지정하세요}"
test_classes=$(mktemp -d)
trap 'rm -rf "$test_classes"' EXIT
source_folder=app/src/io/github/skystory/safedrivecarsender
javac -encoding UTF-8 -Xlint:-options -cp "$PLATFORM_JAR" -d "$test_classes" $(find tests/fakes tests/src -name '*.java') \
    "$source_folder"/{CarSnapshot,AltitudeFilter,CarLocationReader,CarPacket,SenderLog,HotspotNetwork,PhoneSender,VehicleSpeedReader,SettledText,UsbLogSaver}.java
java -Dstdout.encoding=UTF-8 -cp "$test_classes:$PLATFORM_JAR" io.github.skystory.safedrivecarsender.SenderTests
python3 tests/save_usb_test.py
