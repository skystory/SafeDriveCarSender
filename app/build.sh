#!/usr/bin/env bash
# SafeDriveCarSender APK 빌드: aapt → javac → d8 → zipalign → apksigner (Android 4.4 = API 19)
#   필요: JDK 17 이상, zip, aapt·zipalign·apksigner (우분투 패키지 또는 Android SDK build-tools)
#   PLATFORM_JAR      android.jar (API 19 이상)
#   D8_JAR            com.android.tools.r8.D8 가 든 jar (build-tools 의 lib/d8.jar 등)
#   RELEASE_KEYSTORE  서명 키(기본 app/release.keystore). 업데이트하려면 늘 같은 키를 쓴다
set -eu
cd "$(dirname "$0")"
: "${PLATFORM_JAR:?PLATFORM_JAR 에 android.jar 경로를 지정하세요}"
: "${D8_JAR:?D8_JAR 에 d8 이 든 jar 경로를 지정하세요}"
[ -z "${BUILD_TOOLS:-}" ] || PATH=$BUILD_TOOLS:$PATH
RELEASE_KEYSTORE=${RELEASE_KEYSTORE:-release.keystore}
KEYSTORE_PASSWORD=${KEYSTORE_PASSWORD:-safedrivecarsender}
KEY_ALIAS=safedrivecarsender
[ -f "$RELEASE_KEYSTORE" ] || { echo "서명 키가 없습니다: $RELEASE_KEYSTORE (README 의 '서명 키' 참고)" >&2; exit 1; }

build_dir=$(mktemp -d)
trap 'rm -rf "$build_dir"' EXIT
mkdir -p "$build_dir/generated" "$build_dir/classes" "$build_dir/dex" out

aapt package -f -M AndroidManifest.xml -S res -I "$PLATFORM_JAR" -J "$build_dir/generated" -F "$build_dir/unsigned.apk"
find src "$build_dir/generated" -name '*.java' > "$build_dir/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM_JAR" -d "$build_dir/classes" "@$build_dir/sources.txt"
find "$build_dir/classes" -name '*.class' > "$build_dir/classes.txt"
java -cp "$D8_JAR" com.android.tools.r8.D8 --release --min-api 19 --lib "$PLATFORM_JAR" --output "$build_dir/dex" "@$build_dir/classes.txt"
(cd "$build_dir/dex" && zip -q "$build_dir/unsigned.apk" classes.dex)
zipalign -f 4 "$build_dir/unsigned.apk" "$build_dir/aligned.apk"
apksigner sign --ks "$RELEASE_KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KEYSTORE_PASSWORD" \
    --min-sdk-version 19 --v1-signing-enabled true --v2-signing-enabled true --v4-signing-enabled false \
    --out out/SafeDriveCarSender.apk "$build_dir/aligned.apk"
apksigner verify --verbose --min-sdk-version 19 out/SafeDriveCarSender.apk | head -4
